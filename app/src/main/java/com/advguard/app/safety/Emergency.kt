package com.advguard.app.safety

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.Ringtone
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.TelecomManager
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.advguard.app.AdvGuardApp
import com.advguard.app.MainActivity
import com.advguard.app.R
import com.advguard.app.cloud.Cloud
import com.advguard.app.tracking.TrackingRepository
import kotlinx.coroutines.async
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
    data class Done(val summary: String, val test: Boolean) : CrashState
}

/**
 * O que acontece depois de detetar uma queda:
 * contagem decrescente com alarme alto → se ninguém carregar em "Estou bem",
 * envia SMS com a localização a todos os contactos e liga para o número definido.
 */
object Emergency {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var ringtone: Ringtone? = null

    private val _state = MutableStateFlow<CrashState>(CrashState.Idle)
    val state: StateFlow<CrashState> = _state.asStateFlow()

    /** Última posição conhecida, atualizada pelo serviço de gravação. */
    @Volatile var lastLocation: Location? = null
    @Volatile var lastSpeedKmh: Float = 0f

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun trigger(reason: String, test: Boolean = false) {
        if (_state.value is CrashState.Countdown) return
        val cfg = SafetySettings.config.value
        job?.cancel()
        job = scope.launch {
            startAlarm()
            for (s in cfg.countdownSeconds downTo 1) {
                _state.value = CrashState.Countdown(s, reason, test)
                showNotification(s, reason, test)
                delay(1000)
            }
            stopAlarm()
            val summary = if (test) describe(cfg) else sendHelp(cfg, reason)
            _state.value = CrashState.Done(summary, test)
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
            if (!test) showDoneNotification(summary)
        }
    }

    /** "Estou bem": cancela tudo. */
    fun cancel() {
        job?.cancel()
        job = null
        stopAlarm()
        NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        _state.value = CrashState.Idle
    }

    fun dismissDone() {
        if (_state.value is CrashState.Done) _state.value = CrashState.Idle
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
        if (cfg.callNumber.isNotBlank()) append("Ligaria para ${cfg.callNumber}.\n")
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

    @SuppressLint("MissingPermission")
    private suspend fun sendHelp(cfg: SafetyConfig, reason: String): String {
        val link = shareTrack(cfg, reason)
        val text = message(cfg, reason, link)
        val results = mutableListOf<String>()
        results += if (link != null) "Trajeto partilhado: $link" else "Trajeto não partilhado (sem rede ou sem conta)"

        // SMS primeiro: chegam mesmo que a chamada não seja atendida.
        if (cfg.smsTargets.isNotEmpty()) {
            if (granted(android.Manifest.permission.SEND_SMS)) {
                val sms = smsManager()
                for (n in cfg.smsTargets) {
                    val ok = runCatching {
                        sms.sendMultipartTextMessage(n, null, sms.divideMessage(text), null, null)
                    }.isSuccess
                    results += if (ok) "SMS enviado para $n" else "Falhou o SMS para $n"
                }
            } else results += "Sem permissão para enviar SMS"
        }

        // Depois a chamada. O TelecomManager liga sem precisar de abrir um ecrã,
        // por isso funciona com o telemóvel bloqueado e a app em segundo plano.
        if (cfg.callNumber.isNotBlank()) {
            results += if (granted(android.Manifest.permission.CALL_PHONE)) {
                runCatching {
                    val tm = app.getSystemService(TelecomManager::class.java)
                    tm.placeCall(Uri.fromParts("tel", cfg.callNumber, null), Bundle().apply {
                        putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
                    })
                    "A ligar para ${cfg.callNumber}"
                }.getOrElse { "Falhou a chamada para ${cfg.callNumber}" }
            } else "Sem permissão para fazer chamadas"
        }
        return results.joinToString("\n")
    }

    /** Envia um SMS de teste, para confirmar que os números e a permissão estão bem. */
    @SuppressLint("MissingPermission")
    fun sendTestSms(): String {
        val cfg = SafetySettings.config.value
        if (cfg.smsTargets.isEmpty()) return "Não há números para SMS"
        if (!granted(android.Manifest.permission.SEND_SMS)) return "Sem permissão para enviar SMS"
        val sms = smsManager()
        val text = "AdvGuard: isto é um TESTE do alerta de quedas. Está tudo bem."
        return cfg.smsTargets.joinToString("\n") { n ->
            if (runCatching { sms.sendTextMessage(n, null, text, null, null) }.isSuccess) "SMS de teste enviado para $n"
            else "Falhou o SMS para $n"
        }
    }

    private fun smsManager(): SmsManager =
        if (Build.VERSION.SDK_INT >= 31) app.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()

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

    private fun showDoneNotification(summary: String) {
        val nm = NotificationManagerCompat.from(app)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(app, AdvGuardApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Pedido de ajuda enviado")
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentText(summary)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID + 1, n) }
    }

    private const val NOTIFICATION_ID = 20
}
