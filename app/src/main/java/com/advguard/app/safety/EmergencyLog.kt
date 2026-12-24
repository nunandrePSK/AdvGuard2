package com.advguard.app.safety

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registo do que aconteceu em cada queda detetada, com as horas, para depois se saber
 * se o pedido de ajuda saiu mesmo. Fica só no telemóvel, num ficheiro que sobrevive a fechar a app.
 */
object EmergencyLog {
    private const val MAX_LINES = 100
    private lateinit var file: File
    private val _lines = MutableStateFlow<List<String>>(emptyList())

    /** Da linha mais antiga para a mais recente. */
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun init(context: Context) {
        file = File(context.filesDir, "emergency.log")
        _lines.value = runCatching { file.readLines() }.getOrDefault(emptyList())
    }

    fun add(text: String) {
        val time = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())
        _lines.value = (_lines.value + "$time  $text").takeLast(MAX_LINES)
        // Nunca pode impedir o pedido de ajuda (por exemplo, com a memória cheia).
        runCatching { file.writeText(_lines.value.joinToString("\n")) }
    }
}
