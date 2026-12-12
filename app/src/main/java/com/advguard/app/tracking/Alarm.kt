package com.advguard.app.tracking

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.advguard.app.AdvGuardApp
import com.advguard.app.MainActivity
import com.advguard.app.R

/** Som + vibração + notificação para avisar que saíste do percurso. */
class Alarm(private val context: Context) {

    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    fun offRoute(distanceM: Double) {
        tone?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 1500)
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500, 200, 800), -1))
        notify("Fora do percurso", "Estás a ${distanceM.toInt()} m da linha")
    }

    fun backOnRoute() {
        tone?.startTone(ToneGenerator.TONE_PROP_ACK, 400)
        vibrator?.vibrate(VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE))
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    fun clear() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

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
        val n = NotificationCompat.Builder(context, AdvGuardApp.CHANNEL_ALERTS)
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
