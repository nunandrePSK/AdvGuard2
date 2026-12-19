package com.advguard.wear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** No relógio o aviso principal é a vibração no pulso; o som só toca se o relógio tiver altifalante. */
class WatchAlarm(private val context: Context) {

    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    fun offRoute(distanceM: Double, direction: String?) {
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 250, 600, 250, 900), -1))
        tone?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 1200)
        val where = direction?.let { " (linha para $it)" } ?: ""
        notify("Fora do percurso", "Estás a ${distanceM.toInt()} m da linha$where")
    }

    fun backOnRoute() {
        vibrator?.vibrate(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE))
        tone?.startTone(ToneGenerator.TONE_PROP_ACK, 300)
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /** Toque curto: percurso recebido, gravação iniciada, etc. */
    fun tick() {
        vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun clear() = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    fun release() {
        tone?.release()
    }

    private fun notify(title: String, text: String) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, WearApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, n) }
    }

    companion object {
        private const val NOTIFICATION_ID = 2
    }
}
