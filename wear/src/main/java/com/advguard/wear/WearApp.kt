package com.advguard.wear

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class WearApp : Application() {
    override fun onCreate() {
        super.onCreate()
        WearSettings.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_TRACKING, "Gravação de percurso", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_ALERTS, "Alertas de percurso", NotificationManager.IMPORTANCE_HIGH),
            )
        )
    }

    companion object {
        const val CHANNEL_TRACKING = "tracking"
        const val CHANNEL_ALERTS = "alerts"

        /** Para trabalhos curtos que devem acabar mesmo que o ecrã feche (ex.: enviar a volta ao telemóvel). */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
