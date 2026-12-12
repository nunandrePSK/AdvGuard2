package com.advguard.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OdometerValues(val totalM: Double = 0.0, val sinceRefillM: Double = 0.0)

/**
 * Conta-quilómetros guardado no telemóvel (sobrevive a fechar a app):
 * - total: tudo o que já foi gravado;
 * - desde atestar: volta a zero quando carregas no botão da bomba de gasolina.
 * Só conta enquanto estás a gravar.
 */
object Odometer {
    private const val PREFS = "odometer"
    private const val KEY_TOTAL = "total_m"
    private const val KEY_REFILL = "refill_m"

    private lateinit var prefs: SharedPreferences
    private val _values = MutableStateFlow(OdometerValues())
    val values: StateFlow<OdometerValues> = _values.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _values.value = OdometerValues(
            totalM = prefs.getFloat(KEY_TOTAL, 0f).toDouble(),
            sinceRefillM = prefs.getFloat(KEY_REFILL, 0f).toDouble(),
        )
    }

    fun add(meters: Double) {
        if (meters <= 0) return
        val v = _values.value
        save(OdometerValues(v.totalM + meters, v.sinceRefillM + meters))
    }

    fun resetRefill() = save(_values.value.copy(sinceRefillM = 0.0))

    private fun save(v: OdometerValues) {
        _values.value = v
        prefs.edit().putFloat(KEY_TOTAL, v.totalM.toFloat()).putFloat(KEY_REFILL, v.sinceRefillM.toFloat()).apply()
    }
}
