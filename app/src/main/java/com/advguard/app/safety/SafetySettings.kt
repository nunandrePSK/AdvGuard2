package com.advguard.app.safety

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Quão facilmente a app considera que houve uma queda. */
enum class Sensitivity(
    val label: String,
    val impactG: Float,        // pico de aceleração considerado impacto
    val tiltDeg: Float,        // inclinação face à posição de condução
    val stillSeconds: Int,     // tempo parado/deitado antes de alarmar
) {
    HIGH("Alta", impactG = 3.0f, tiltDeg = 40f, stillSeconds = 10),
    NORMAL("Normal", impactG = 4.0f, tiltDeg = 50f, stillSeconds = 15),
    LOW("Baixa", impactG = 5.5f, tiltDeg = 60f, stillSeconds = 25),
}

data class SafetyConfig(
    val enabled: Boolean = false,
    val riderName: String = "",
    val smsNumbers: List<String> = emptyList(),
    val callNumber: String = "",
    val sensitivity: Sensitivity = Sensitivity.HIGH,
    val countdownSeconds: Int = 30,
) {
    /** Os números de SMS preenchidos (os campos vazios ficam de fora). */
    val smsTargets: List<String> get() = smsNumbers.map { it.trim() }.filter { it.isNotEmpty() }
    val ready: Boolean get() = enabled && (smsTargets.isNotEmpty() || callNumber.isNotBlank())
}

/** Definições da deteção de quedas, guardadas no telemóvel. */
object SafetySettings {
    private const val PREFS = "safety"
    private lateinit var appContext: Context
    private val _config = MutableStateFlow(SafetyConfig())
    val config: StateFlow<SafetyConfig> = _config.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        val p = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _config.value = SafetyConfig(
            enabled = p.getBoolean("enabled", false),
            riderName = p.getString("rider", "") ?: "",
            smsNumbers = (p.getString("sms", "") ?: "").split(";").map { it.trim() },
            callNumber = p.getString("call", "") ?: "",
            sensitivity = runCatching { Sensitivity.valueOf(p.getString("sens", "HIGH")!!) }.getOrDefault(Sensitivity.HIGH),
            countdownSeconds = p.getInt("countdown", 30),
        )
    }

    fun update(block: (SafetyConfig) -> SafetyConfig) {
        val c = block(_config.value)
        _config.value = c
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", c.enabled)
            .putString("rider", c.riderName)
            .putString("sms", c.smsNumbers.joinToString(";"))
            .putString("call", c.callNumber)
            .putString("sens", c.sensitivity.name)
            .putInt("countdown", c.countdownSeconds)
            .apply()
    }
}
