package com.advguard.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.advguard.app.data.Odometer
import org.maplibre.android.MapLibre

class AdvGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // O MapLibre tem de ser inicializado uma vez antes de criar qualquer mapa.
        MapLibre.getInstance(this)
        Odometer.init(this)

        val channel = NotificationChannel(
            CHANNEL_TRACKING,
            "Gravação de percurso",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "Mostra que o percurso está a ser gravado" }
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            "Alertas de percurso",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = "Avisa quando sais do percurso que estás a seguir" }
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, alerts))
    }

    companion object {
        const val CHANNEL_TRACKING = "tracking"
        const val CHANNEL_ALERTS = "alerts"
    }
}
