package com.advguard.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.advguard.app.data.Odometer
import com.advguard.app.safety.Emergency
import com.advguard.app.safety.EmergencyLog
import com.advguard.app.cloud.Cloud
import com.advguard.app.cloud.Supabase
import com.advguard.app.safety.SafetySettings
import org.maplibre.android.MapLibre

class AdvGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // O MapLibre tem de ser inicializado uma vez antes de criar qualquer mapa.
        MapLibre.getInstance(this)
        Odometer.init(this)
        SafetySettings.init(this)
        EmergencyLog.init(this)
        Emergency.init(this)
        Supabase.init(this)
        Cloud.init(this)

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
        val crash = NotificationChannel(
            CHANNEL_CRASH,
            "Queda detetada",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Contagem decrescente antes de pedir ajuda"
            setSound(null, null)   // o som é o alarme tocado pela app
        }
        val watch = NotificationChannel(
            CHANNEL_WATCH,
            "Voltas do relógio",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = "Avisa quando chega uma volta gravada no relógio" }
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, alerts, crash, watch))
    }

    companion object {
        const val CHANNEL_TRACKING = "tracking"
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_CRASH = "crash"
        const val CHANNEL_WATCH = "watch"
    }
}
