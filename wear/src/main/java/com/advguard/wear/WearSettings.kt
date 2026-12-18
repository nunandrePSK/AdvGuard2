package com.advguard.wear

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Definições do relógio, guardadas no próprio relógio. */
data class WearConfig(
    /** De quantos em quantos segundos se pede uma posição ao GPS. Mais segundos = mais bateria. */
    val gpsIntervalSec: Int = 5,
    /** A partir de quantos metros da linha se considera fora do percurso. */
    val offRouteM: Int = 50,
    /** Ao parar a gravação, mandar a volta para a app do telemóvel. */
    val autoSendToPhone: Boolean = true,
)

object WearSettings {
    val gpsIntervals = listOf(1, 3, 5, 10, 20, 30)
    val offRouteOptions = listOf(25, 50, 100)

    private lateinit var prefs: SharedPreferences
    private val _config = MutableStateFlow(WearConfig())
    val config: StateFlow<WearConfig> = _config.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("wear_settings", Context.MODE_PRIVATE)
        _config.value = WearConfig(
            gpsIntervalSec = prefs.getInt("gps", 5),
            offRouteM = prefs.getInt("offroute", 50),
            autoSendToPhone = prefs.getBoolean("autosend", true),
        )
    }

    fun update(block: (WearConfig) -> WearConfig) {
        val c = block(_config.value)
        _config.value = c
        prefs.edit()
            .putInt("gps", c.gpsIntervalSec)
            .putInt("offroute", c.offRouteM)
            .putBoolean("autosend", c.autoSendToPhone)
            .apply()
    }

    /** Passa para a opção seguinte da lista (para mudar com um toque no relógio). */
    fun <T> next(list: List<T>, current: T): T = list[(list.indexOf(current) + 1) % list.size]
}
