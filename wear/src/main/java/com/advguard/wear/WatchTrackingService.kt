package com.advguard.wear

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import com.advguard.app.data.TrackPoint
import com.advguard.app.data.TrackStore
import com.advguard.app.data.bearingDegrees
import com.advguard.app.data.compassName
import com.advguard.app.data.distanceMeters
import com.advguard.app.sync.WearSync
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Serviço que grava o GPS com o ecrã do relógio apagado.
 *
 * Para poupar bateria:
 * - pede uma posição a cada N segundos (definição "GPS", por omissão 5 s);
 * - usa o "Fused Location" da Google: se o telemóvel estiver por perto, o relógio pode usar
 *   a posição do telemóvel em vez de ligar o seu próprio GPS;
 * - não segura o processador acordado (sem "wake lock"): o sistema acorda a app só quando há posição nova.
 */
class WatchTrackingService : LifecycleService() {

    private lateinit var store: TrackStore
    private lateinit var fused: FusedLocationProviderClient
    private lateinit var alarm: WatchAlarm
    private var lastSaved: TrackPoint? = null
    private var offRouteCount = 0
    private var lastAlarmAt = 0L
    private var requesting = false

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { onLocation(it) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = TrackStore(this)
        fused = LocationServices.getFusedLocationProviderClient(this)
        alarm = WatchAlarm(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_STOP -> stop()
        }
        return START_STICKY
    }

    private fun start() {
        if (WatchRepository.state.value.recording) return

        val notification = buildNotification("A iniciar…")
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)

        val id = store.newTrackId()
        lastSaved = null
        offRouteCount = 0
        WatchRepository.update {
            it.copy(
                recording = true, trackId = id, startTime = System.currentTimeMillis(),
                points = emptyList(), distanceM = 0.0, speedKmh = 0f,
            )
        }
        alarm.tick()

        // Se mudares o intervalo do GPS a meio, aplica logo.
        lifecycleScope.launch {
            WearSettings.config.map { it.gpsIntervalSec }.distinctUntilChanged().collect { requestUpdates(it) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(intervalSec: Int) {
        if (requesting) fused.removeLocationUpdates(callback)
        val ms = intervalSec * 1000L
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, ms)
            .setMinUpdateIntervalMillis(ms)
            .setWaitForAccurateLocation(false)
            .build()
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
        requesting = true
    }

    private fun stop() {
        // Pode chegar mais do que um pedido de parar: só o primeiro conta (senão a volta era enviada duas vezes).
        if (!WatchRepository.state.value.recording) {
            stopSelf()
            return
        }
        if (requesting) fused.removeLocationUpdates(callback)
        requesting = false
        alarm.clear()
        val s = WatchRepository.state.value
        WatchRepository.stopFollow()
        WatchRepository.update { it.copy(recording = false, speedKmh = 0f) }

        // Manda a volta para o telemóvel (se estiver longe, segue quando voltarem a ligar).
        val id = s.trackId
        if (id != null && s.points.size >= 2 && WearSettings.config.value.autoSendToPhone) {
            val ctx = applicationContext
            WearApp.scope.launch {
                runCatching { WearSync.send(ctx, WearSync.PATH_TRACK, store.nameOf(id, s.startTime), store.loadRaw(id)) }
            }
        }

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun onLocation(loc: Location) {
        val id = WatchRepository.state.value.trackId ?: return
        val speedKmh = if (loc.hasSpeed()) loc.speed * 3.6f else 0f
        WatchRepository.update {
            it.copy(
                speedKmh = speedKmh,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
                lat = loc.latitude,
                lon = loc.longitude,
                bearing = if (loc.hasBearing() && speedKmh > 2f) loc.bearing else it.bearing,
            )
        }

        // Leituras muito imprecisas (por exemplo logo ao ligar o GPS) não entram no percurso.
        if (loc.hasAccuracy() && loc.accuracy > MAX_ACCURACY_M) return

        checkRoute(loc)

        val point = TrackPoint(
            time = loc.time,
            lat = loc.latitude,
            lon = loc.longitude,
            alt = if (loc.hasAltitude()) loc.altitude else null,
            speed = if (loc.hasSpeed()) loc.speed else null,
            accuracy = if (loc.hasAccuracy()) loc.accuracy else null,
        )

        // Parado, o GPS "dança": só guarda se andou alguns metros ou passou algum tempo.
        val prev = lastSaved
        val moved = prev?.let { distanceMeters(it, point) } ?: 0.0
        if (prev != null && moved < MIN_STEP_M && point.time - prev.time < MAX_GAP_MS) return

        // Fica com a altitude tal como o GPS a deu; a correção para o nível do mar é feita ao ler (TrackStore.load).
        store.append(id, point)
        lastSaved = point
        WatchRepository.update { it.copy(points = it.points + point, distanceM = it.distanceM + moved) }
        refreshNotification()
    }

    /** Compara a posição com o percurso a seguir e vibra se te afastares. */
    private fun checkRoute(loc: Location) {
        val follower = WatchRepository.follower ?: run { offRouteCount = 0; return }
        val progress = follower.progress(loc.latitude, loc.longitude) ?: return
        val wasOff = WatchRepository.state.value.follow?.offRoute == true
        val config = WearSettings.config.value
        val limit = config.offRouteM.toDouble()

        // Com o GPS lento (a pé), 2 leituras seguidas fora chegam; com o GPS rápido, esperamos 3.
        val needed = if (config.gpsIntervalSec >= 5) 2 else 3
        offRouteCount = if (progress.offRouteM > limit) offRouteCount + 1 else 0
        val nowOff = offRouteCount >= needed || (wasOff && progress.offRouteM > limit * 0.7)

        val now = System.currentTimeMillis()
        if (nowOff && (!wasOff || now - lastAlarmAt > ALARM_REPEAT_MS)) {
            val dir = compassName(bearingDegrees(loc.latitude, loc.longitude, progress.nearLat, progress.nearLon))
            alarm.offRoute(progress.offRouteM, dir)
            lastAlarmAt = now
        } else if (!nowOff && wasOff) {
            alarm.backOnRoute()
        }
        WatchRepository.update { s -> s.copy(follow = s.follow?.copy(progress = progress, offRoute = nowOff)) }
    }

    private fun refreshNotification() {
        val s = WatchRepository.state.value
        val text = String.format(Locale.forLanguageTag("pt-PT"), "%.2f km · %s", s.distanceM / 1000, formatDuration(System.currentTimeMillis() - s.startTime))
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(text)) }
        }
    }

    /**
     * A notificação obrigatória do serviço. Com o "Ongoing Activity" aparece também um ícone
     * no mostrador do relógio: um toque e voltas à app.
     */
    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, WearApp.CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("A gravar percurso")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_notification)
            .setTouchIntent(open)
            .build()
            .apply(applicationContext)
        return builder.build()
    }

    override fun onDestroy() {
        if (requesting) fused.removeLocationUpdates(callback)
        alarm.release()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val NOTIFICATION_ID = 1
        private const val MAX_ACCURACY_M = 40f
        private const val MIN_STEP_M = 3.0
        private const val MAX_GAP_MS = 30_000L
        private const val ALARM_REPEAT_MS = 20_000L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, WatchTrackingService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, WatchTrackingService::class.java).setAction(ACTION_STOP))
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
