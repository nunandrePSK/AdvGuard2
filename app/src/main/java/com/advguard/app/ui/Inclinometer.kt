package com.advguard.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Inclinómetro: inclinação lateral (a deitar a mota) e subida/descida.
 * Toca nele com a mota direita e parada para pôr o zero (o suporte nunca fica perfeito).
 * Guarda a inclinação máxima para cada lado durante a volta.
 */
@Composable
fun Inclinometer(recording: Boolean, modifier: Modifier = Modifier, compact: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("inclinometer", Context.MODE_PRIVATE) }
    var rawRoll by remember { mutableFloatStateOf(0f) }
    var rawPitch by remember { mutableFloatStateOf(0f) }
    var zeroRoll by remember { mutableFloatStateOf(prefs.getFloat("roll0", 0f)) }
    var zeroPitch by remember { mutableFloatStateOf(prefs.getFloat("pitch0", 0f)) }
    var maxLeft by remember { mutableFloatStateOf(0f) }
    var maxRight by remember { mutableFloatStateOf(0f) }

    // Começa uma volta nova: limpa os máximos.
    LaunchedEffect(recording) { if (recording) { maxLeft = 0f; maxRight = 0f } }

    DisposableEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java)
        @Suppress("DEPRECATION")
        val display = context.getSystemService(WindowManager::class.java).defaultDisplay
        val g = FloatArray(3)
        var ready = false
        var lastUi = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                // Média lenta para a vibração do motor não fazer a agulha dançar.
                if (!ready) { e.values.copyInto(g, 0, 0, 3); ready = true }
                else for (i in 0..2) g[i] += 0.03f * (e.values[i] - g[i])
                // O ecrã só atualiza 2 vezes por segundo, para ser legível a andar.
                val now = System.currentTimeMillis()
                if (now - lastUi < 500) return
                lastUi = now
                // Passa para as coordenadas do ecrã, conforme a rotação (retrato/paisagem).
                val (sx, sy) = when (display.rotation) {
                    Surface.ROTATION_90 -> -g[1] to g[0]
                    Surface.ROTATION_180 -> -g[0] to -g[1]
                    Surface.ROTATION_270 -> g[1] to -g[0]
                    else -> g[0] to g[1]
                }
                // Arredonda ao grau: evita a agulha a tremer com variações mínimas.
                rawRoll = Math.round(Math.toDegrees(atan2(sx, sy).toDouble())).toFloat()
                rawPitch = Math.round(Math.toDegrees(atan2(g[2], hypot(sx, sy)).toDouble())).toFloat()
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { sm.unregisterListener(listener) }
    }

    val roll = normalize(rawRoll - zeroRoll)    // positivo = deitada para a direita
    val pitch = rawPitch - zeroPitch           // positivo = a subir
    if (recording) {
        if (roll < 0) maxLeft = max(maxLeft, -roll) else maxRight = max(maxRight, roll)
    }

    Row(
        modifier.background(Color(0xFF1C1C1E), RoundedCornerShape(10.dp))
            .clickable {
                zeroRoll = rawRoll; zeroPitch = rawPitch
                prefs.edit().putFloat("roll0", rawRoll).putFloat("pitch0", rawPitch).apply()
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true), contentAlignment = Alignment.Center) {
            Horizon(roll, pitch)
        }
        Column(Modifier.weight(1f)) {
            val side = when { roll < -1 -> "E"; roll > 1 -> "D"; else -> "" }
            Text("Inclinação", color = Color.Gray, fontSize = if (compact) 11.sp else 13.sp)
            Text(
                "${abs(roll).toInt()}° $side", color = leanColor(abs(roll)),
                fontSize = if (compact) 22.sp else 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
            Text(
                (if (pitch >= 0) "▲ " else "▼ ") + "${abs(pitch).toInt()}°  ·  máx E ${maxLeft.toInt()}° D ${maxRight.toInt()}°",
                color = Color.Gray, fontSize = if (compact) 11.sp else 13.sp, maxLines = 1,
            )
        }
    }
}

/** Horizonte artificial: a linha mostra a inclinação, sobe/desce com o declive. */
@Composable
private fun Horizon(roll: Float, pitch: Float) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val r = size.minDimension / 2
        val c = center
        drawCircle(Color(0xFF2C2C30), r, c)
        val shift = (pitch.coerceIn(-45f, 45f) / 45f) * r * 0.6f
        rotate(-roll, c) {
            drawLine(Color(0xFFFF8F00), Offset(c.x - r * 0.85f, c.y + shift), Offset(c.x + r * 0.85f, c.y + shift), strokeWidth = 4.dp.toPx())
        }
        // Marca fixa da mota (referência).
        drawLine(Color.White, Offset(c.x - r * 0.3f, c.y), Offset(c.x + r * 0.3f, c.y), strokeWidth = 2.dp.toPx())
        drawCircle(Color.White, 3.dp.toPx(), c)
        drawCircle(Color.Gray, r, c, style = Stroke(1.dp.toPx()))
    }
}

private fun leanColor(deg: Float) = when {
    deg >= 40 -> Color(0xFFEF5350)
    deg >= 25 -> Color(0xFFFFB74D)
    else -> Color.White
}

private fun normalize(a: Float): Float {
    var x = a
    while (x > 180) x -= 360
    while (x < -180) x += 360
    return x
}
