package com.advguard.app.tracking

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import com.advguard.app.AdvGuardApp
import com.advguard.app.MainActivity
import com.advguard.app.R
import com.advguard.app.data.Geoid
import com.advguard.app.data.Odometer
import com.advguard.app.data.TrackPoint
import com.advguard.app.data.TrackStore
import com.advguard.app.data.atSeaLevel
import com.advguard.app.data.distanceMeters
import com.advguard.app.safety.CrashDetector
import com.advguard.app.cloud.Cloud
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.advguard.app.safety.Emergency
import com.advguard.app.safety.SafetySettings
import java.util.Locale

/**
 * Serviço em primeiro plano que grava o GPS mesmo com o ecrã desligado.
 * O Android obriga a mostrar uma notificação enquanto ele corre.
 */
class TrackingService : LifecycleService() {

    private lateinit var store: TrackStore
    private lateinit var locationManager: LocationManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastSaved: TrackPoint? = null
    private lateinit var alarm: Alarm
    private var offRouteCount = 0
    private var lastAlarmAt = 0L
    private var crashDetector: CrashDetector? = null
    private var motion: MotionRecorder? = null
    private var liveJob: Job? = null

    private val listener = LocationListener { onLocation(it) }

    override fun onCreate() {
        super.onCreate()
        store = TrackStore(this)
        locationManager = getSystemService(LocationManager::class.java)
        alarm = Alarm(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_STOP -> stop()
            ACTION_TEST_CRASH -> crashDetector?.testArm()
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission", "WakelockTimeout")
    private fun start() {
        if (TrackingRepository.state.value.recording) return

        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification("A iniciar…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AdvGuard:tracking")
            .apply { acquire() }

        val id = store.newTrackId()
        lastSaved = null
        TrackingRepository.update {
            TrackingState(recording = true, trackId = id, startTime = System.currentTimeMillis())
        }

        // Inclinação e impactos, guardados com cada ponto da volta.
        motion = MotionRecorder(this).also { it.start() }

        // Deteção de quedas, só se estiver ligada e com pelo menos um contacto.
        if (SafetySettings.config.value.ready) {
            crashDetector = CrashDetector(
                this,
                sensitivity = { SafetySettings.config.value.sensitivity },
                onCrash = { reason, test -> Emergency.trigger(reason, test = test) },
            ).also { it.start() }
        }
        TrackingRepository.update { it.copy(crashDetection = crashDetector != null) }

        // Partilha da posição com o grupo, de 15 em 15 segundos.
        liveJob = lifecycleScope.launch {
            while (true) {
                val c = Cloud.settings.value
                val loc = Emergency.lastLocation
                if (Cloud.ready && c.shareLive && c.groupId != null) {
                    runCatching {
                        if (loc != null) Cloud.publishPosition(loc.latitude, loc.longitude, Emergency.lastSpeedKmh, if (loc.hasBearing()) loc.bearing else null)
                        Cloud.refreshFriends()
                    }
                }
                delay(15_000)
            }
        }

        // Pede uma posição por segundo ao GPS.
        locationManager.requestLocationUpdates(
            LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper(),
        )
    }

    private fun stop() {
        liveJob?.cancel()
        liveJob = null
        Cloud.clearFriends()
        crashDetector?.stop()
        crashDetector = null
        motion?.stop()
        motion = null
        locationManager.removeUpdates(listener)
        alarm.clear()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        TrackingRepository.update { it.copy(recording = false, speedKmh = 0f) }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun onLocation(loc: Location) {
        val state = TrackingRepository.state.value
        val id = state.trackId ?: return
        val speedKmh = if (loc.hasSpeed()) loc.speed * 3.6f else 0f
        crashDetector?.onSpeed(speedKmh)
        Emergency.lastLocation = loc
        Emergency.lastSpeedKmh = speedKmh

        // Atualiza sempre a velocidade e a precisão no ecrã.
        TrackingRepository.update {
            it.copy(
                speedKmh = speedKmh,
                altitudeM = if (loc.hasAltitude()) Geoid.toSeaLevel(loc.altitude, loc.latitude, loc.longitude) else it.altitudeM,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
            )
        }

        // Ignora leituras muito imprecisas (por exemplo, logo ao ligar o GPS).
        if (loc.hasAccuracy() && loc.accuracy > MAX_ACCURACY_M) return

        checkRoute(loc)

        val reading = TrackPoint(
            time = loc.time,
            lat = loc.latitude,
            lon = loc.longitude,
            alt = if (loc.hasAltitude()) loc.altitude else null,
            speed = if (loc.hasSpeed()) loc.speed else null,
            accuracy = if (loc.hasAccuracy()) loc.accuracy else null,
        )

        // Parado, o GPS "dança": só guarda se andou alguns metros ou passou algum tempo.
        val prev = lastSaved
        val moved = prev?.let { distanceMeters(it, reading) } ?: 0.0
        if (prev != null && moved < MIN_STEP_M && reading.time - prev.time < MAX_GAP_MS) return

        // Os sensores acumulam desde o último ponto guardado, para nenhum impacto se perder pelo meio.
        val point = reading.copy(motion = motion?.take())
        // No ficheiro fica a altitude do GPS; no ecrã, a altitude ao nível do mar (ver TrackStore.load).
        store.append(id, point)
        Odometer.add(moved)
        lastSaved = point
        TrackingRepository.update {
            it.copy(points = it.points + point.atSeaLevel(), distanceM = it.distanceM + moved)
        }
        refreshNotification()
    }

    /** Compara a posição com o percurso a seguir e dá o alarme se te afastares. */
    private fun checkRoute(loc: Location) {
        val follower = FollowRepository.follower ?: run { offRouteCount = 0; return }
        val progress = follower.progress(loc.latitude, loc.longitude) ?: return
        val wasOff = FollowRepository.state.value?.offRoute == true
        val limit = FollowRepository.OFF_ROUTE_M

        // Só dá o alarme ao fim de 3 leituras seguidas fora, para não disparar com um salto do GPS.
        offRouteCount = if (progress.offRouteM > limit) offRouteCount + 1 else 0
        val nowOff = when {
            offRouteCount >= 3 -> true
            wasOff && progress.offRouteM > limit * 0.7 -> true
            else -> false
        }

        val now = System.currentTimeMillis()
        if (nowOff && (!wasOff || now - lastAlarmAt > ALARM_REPEAT_MS)) {
            alarm.offRoute(progress.offRouteM)
            lastAlarmAt = now
        } else if (!nowOff && wasOff) {
            alarm.backOnRoute()
        }
        FollowRepository.update { it.copy(progress = progress, offRoute = nowOff) }
    }

    private fun refreshNotification() {
        val s = TrackingRepository.state.value
        val text = String.format(Locale.forLanguageTag("pt-PT"), "%.2f km · %s", s.distanceM / 1000, formatDuration(System.currentTimeMillis() - s.startTime))
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(text)) }
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, AdvGuardApp.CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("A gravar percurso")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onDestroy() {
        crashDetector?.stop()
        motion?.stop()
        locationManager.removeUpdates(listener)
        alarm.release()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val ACTION_TEST_CRASH = "test_crash"
        private const val NOTIFICATION_ID = 1
        private const val MAX_ACCURACY_M = 30f
        private const val MIN_STEP_M = 3.0
        private const val MAX_GAP_MS = 15_000L
        private const val ALARM_REPEAT_MS = 15_000L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, TrackingService::class.java).setAction(ACTION_START))
        }

        /** Arma a deteção em modo de teste (só funciona a gravar). */
        fun testCrash(context: Context) {
            context.startService(Intent(context, TrackingService::class.java).setAction(ACTION_TEST_CRASH))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TrackingService::class.java).setAction(ACTION_STOP))
        }
    }
}

fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
