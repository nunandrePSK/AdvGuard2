package com.advguard.app.safety

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.Ringtone
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.TelecomManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.advguard.app.AdvGuardApp
import com.advguard.app.MainActivity
import com.advguard.app.R
import com.advguard.app.cloud.Cloud
import com.advguard.app.tracking.TrackingRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface CrashState {
    data object Idle : CrashState
    data class Countdown(val secondsLeft: Int, val reason: String, val test: Boolean) : CrashState
    /** [pending]: ainda há SMS por sair e a app continua a tentar. */
    data class Done(val summary: String, val test: Boolean, val pending: Boolean = false) : CrashState
}

/**
 * O que acontece depois de detetar uma queda:
 * contagem decrescente com alarme alto → se ninguém carregar em "Estou bem",
 * envia SMS com a localização a todos os contactos e liga para o número definido.
 * Tudo o que acontece fica no [EmergencyLog].
 */
object Emergency {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var ringtone: Ringtone? = null
    private val smsSender by lazy { SmsSender(app) }

    private val _state = MutableStateFlow<CrashState>(CrashState.Idle)
    val state: StateFlow<CrashState> = _state.asStateFlow()

    /** Última posição conhecida, atualizada pelo serviço de gravação. */
    @Volatile var lastLocation: Location? = null
    @Volatile var lastSpeedKmh: Float = 0f

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun trigger(reason: String, test: Boolean = false) {
        val now = _state.value
        if (now is CrashState.Countdown) return
        // Um teste nunca pode parar um pedido de ajuda a sério que ainda está a tentar sair.
        if (test && now is CrashState.Done && now.pending) return
        val cfg = SafetySettings.config.value
        job?.cancel()
        if (!test) EmergencyLog.add("Queda detetada: $reason")
        job = scope.launch {
            startAlarm()
            for (s in cfg.countdownSeconds downTo 1) {
                _state.value = CrashState.Countdown(s, reason, test)
                showNotification(s, reason, test)
                delay(1000)
            }
            stopAlarm()
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
            if (test) _state.value = CrashState.Done(describe(cfg), test = true) else sendHelp(cfg, reason)
        }
    }

    /** "Estou bem": cancela tudo, incluindo os SMS que ainda não saíram. */
    fun cancel() {
        val now = _state.value
        if (now is CrashState.Countdown && !now.test) EmergencyLog.add("Cancelado: estás bem")
        if (now is CrashState.Done && now.pending) {
            EmergencyLog.add("Paraste de repetir o SMS")
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID + 1)
        }
        job?.cancel()
        job = null
        stopAlarm()
        NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        _state.value = CrashState.Idle
    }

    fun dismissDone() {
        val now = _state.value
        if (now is CrashState.Done && !now.pending) _state.value = CrashState.Idle
    }

    // ---------- alarme ----------

    private fun startAlarm() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(app, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        }
        vibrator()?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 400), 0))
    }

    private fun stopAlarm() {
        runCatching { ringtone?.stop() }
        ringtone = null
        vibrator()?.cancel()
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") app.getSystemService(Vibrator::class.java)

    // ---------- pedir ajuda ----------

    private fun message(cfg: SafetyConfig, reason: String, trackLink: String?): String {
        val who = cfg.riderName.ifBlank { "o condutor" }
        val loc = lastLocation
        val time = SimpleDateFormat("HH:mm", Locale.forLanguageTag("pt-PT")).format(Date(loc?.time ?: System.currentTimeMillis()))
        val where = if (loc != null) {
            String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", loc.latitude, loc.longitude) +
                (if (loc.hasAccuracy()) " (±${loc.accuracy.toInt()} m, $time)" else " ($time)")
        } else "sem posição GPS"
        val track = if (trackLink != null) " Trajeto feito até lá: $trackLink" else ""
        return "AdvGuard: possível queda de $who. Não respondeu ao alarme. Localização: $where.$track Motivo: $reason."
    }

    private fun describe(cfg: SafetyConfig): String = buildString {
        append("TESTE: nada foi enviado.\n")
        if (cfg.smsTargets.isNotEmpty()) append("Enviaria SMS para ${cfg.smsTargets.joinToString(", ")}.\n")
        if (cfg.callNumber.isNotBlank()) append("Ligaria para ${cfg.callNumber}, ${route(headsetName())}.\n")
        append(if (Cloud.ready) "O SMS levaria um link para o trajeto feito." else "Sem conta iniciada: o SMS não levaria o link do trajeto.")
    }

    /** Tenta pôr o trajeto na nuvem (no máximo 12 s, para não atrasar o SMS). */
    private suspend fun shareTrack(cfg: SafetyConfig, reason: String): String? {
        val loc = lastLocation
        // Corre à parte: se a rede estiver péssima, o SMS não fica à espera mais de 12 s.
        val upload = scope.async(Dispatchers.IO) {
            runCatching {
                Cloud.createEmergencyShare(
                    riderName = cfg.riderName.ifBlank { "Condutor" }, reason = reason,
                    lat = loc?.latitude, lon = loc?.longitude, accuracy = loc?.takeIf { it.hasAccuracy() }?.accuracy,
                    points = TrackingRepository.state.value.points,
                )
            }.getOrNull()
        }
        return withTimeoutOrNull(12_000) { upload.await() }
    }

    /** Envia os SMS e faz a chamada, e vai atualizando o resumo no ecrã (ver [HelpSender]). */
    private suspend fun sendHelp(cfg: SafetyConfig, reason: String) {
        val link = shareTrack(cfg, reason)
        val text = message(cfg, reason, link)
        val canSms = cfg.smsTargets.isEmpty() || granted(android.Manifest.permission.SEND_SMS)
        if (!canSms) EmergencyLog.add("Sem permissão para enviar SMS")
        val header = listOfNotNull(
            if (link != null) "Trajeto partilhado: $link" else "Trajeto não partilhado (sem rede ou sem conta)",
            "Sem permissão para enviar SMS".takeIf { !canSms },
        )
        HelpSender(
            numbers = if (canSms) cfg.smsTargets.distinct() else emptyList(),
            sendSms = { n -> smsSender.send(n, text) },
            placeCall = { placeCall(cfg) },
            inCall = { app.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_IN_CALL },
            log = EmergencyLog::add,
            show = { lines, pending ->
                val summary = (header + lines).joinToString("\n")
                _state.value = CrashState.Done(summary, test = false, pending = pending)
                showDoneNotification(summary, pending)
            },
            now = SystemClock::elapsedRealtime,
        ).run()
    }

    /**
     * Liga para o número de emergência. O TelecomManager liga sem precisar de abrir um ecrã,
     * por isso funciona com o telemóvel bloqueado e a app em segundo plano.
     */
    @SuppressLint("MissingPermission")
    private fun placeCall(cfg: SafetyConfig): String? {
        if (cfg.callNumber.isBlank()) return null
        val result = if (granted(android.Manifest.permission.CALL_PHONE)) {
            val headset = headsetName()
            runCatching {
                app.getSystemService(TelecomManager::class.java)
                    .placeCall(Uri.fromParts("tel", cfg.callNumber, null), Bundle().apply {
                        // Pedir alta voz tirava o som do auricular do capacete, e podes estar longe da mota.
                        if (headset == null) putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
                    })
                "A ligar para ${cfg.callNumber} (${route(headset)})"
            }.getOrElse { "Falhou a chamada para ${cfg.callNumber}" }
        } else "Sem permissão para fazer chamadas"
        EmergencyLog.add(result)
        return result
    }

    private fun route(headset: String?) = if (headset != null) "pelo auricular $headset" else "em alta voz"

    /** O nome do auricular ligado que dá para chamadas, ou null se não houver nenhum. */
    private fun headsetName(): String? =
        app.getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            // O relógio também aparece como auricular Bluetooth, mas a chamada não deve contar com ele.
            .firstOrNull { it.type in HEADSETS && !it.productName.contains("watch", ignoreCase = true) }
            ?.productName?.toString()

    /** Envia um SMS de teste e espera pela confirmação, para saber que os números e a permissão estão bem. */
    suspend fun sendTestSms(): String = coroutineScope {
        val cfg = SafetySettings.config.value
        if (cfg.smsTargets.isEmpty()) return@coroutineScope "Não há números para SMS"
        if (!granted(android.Manifest.permission.SEND_SMS)) return@coroutineScope "Sem permissão para enviar SMS"
        val text = "AdvGuard: isto é um TESTE do alerta de quedas. Está tudo bem."
        cfg.smsTargets.distinct().map { n -> async { n to smsSender.send(n, text) } }.map { it.await() }
            .joinToString("\n") { (n, failure) ->
                if (failure == null) "SMS de teste enviado para $n" else "O SMS para $n não saiu: $failure"
            }
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

    // ---------- notificações ----------

    private fun showNotification(seconds: Int, reason: String, test: Boolean) {
        val nm = NotificationManagerCompat.from(app)
        if (!nm.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            app, 10, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val ok = PendingIntent.getBroadcast(
            app, 11, Intent(app, ImOkReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, AdvGuardApp.CHANNEL_CRASH)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle((if (test) "[TESTE] " else "") + "Queda detetada! Pedido de ajuda em $seconds s")
            .setContentText(reason)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)
            .addAction(0, "ESTOU BEM", ok)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, n) }
    }

    private fun showDoneNotification(summary: String, pending: Boolean) {
        val nm = NotificationManagerCompat.from(app)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(app, AdvGuardApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (pending) "A pedir ajuda…" else "Pedido de ajuda terminado")
            .setOnlyAlertOnce(true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentText(summary)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID + 1, n) }
    }

    private const val NOTIFICATION_ID = 20

    private val HEADSETS = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
    )
}
