package com.advguard.app.sync

import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.advguard.app.AdvGuardApp
import com.advguard.app.MainActivity
import com.advguard.app.R

/** No telemóvel: recebe as voltas gravadas no relógio. Ficam na lista com o id a começar por "rel_". */
class WatchTrackReceiver : TrackReceiverService() {
    override val acceptPath = WearSync.PATH_TRACK
    override val idPrefix = "rel_"

    /** Avisa com uma notificação; tocar nela abre a app. */
    override fun onReceived(name: String, id: String) {
        val nm = NotificationManagerCompat.from(this)
        if (!nm.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, AdvGuardApp.CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Volta recebida do relógio")
            .setContentText(name)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(id.hashCode(), n) }
    }
}
