package com.advguard.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.advguard.app.data.RideAnalysis
import com.advguard.app.tracking.formatDuration
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

private val LINE = Color(0xFFE67E00)
private val GRID = Color(0xFF3A3A40)
private const val GAP_MS = 60_000L   // buraco maior do que isto (sem GPS): a linha interrompe-se

/**
 * Gráfico de um valor ao longo do tempo da volta. Todos os gráficos partilham [range] e [selected],
 * por isso a linha vertical anda ao mesmo tempo em todos.
 */
@Composable
fun TimeChart(
    title: String,
    ride: RideAnalysis,
    values: List<Float?>,
    range: LongRange,
    selected: Int?,
    format: (Float) -> String,
    onSelect: (Int) -> Unit,
    limit: Float? = null,
    symmetric: Boolean = false,
) {
    // A escala é a da volta toda: assim o zoom não faz um troço calmo parecer violento.
    val scale = remember(values, limit, symmetric) { axis(values.filterNotNull(), limit, symmetric) } ?: return
    val text = rememberTextMeasurer()
    val label = TextStyle(color = Color(0xFFAAAAAF), fontSize = 11.sp)
    val currentRange by rememberUpdatedState(range)
    val select by rememberUpdatedState(onSelect)

    Column(
        Modifier.fillMaxWidth().background(Color(0xFF1C1C1E), RoundedCornerShape(10.dp)).padding(10.dp),
    ) {
        Row {
            Text(title, color = Color(0xFFCCCCD0), fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
            selected?.let { values[it] }?.let {
                Text(format(it), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Canvas(
            Modifier.fillMaxWidth().height(118.dp).padding(top = 6.dp)
                .pointerInput(ride) { detectTapGestures { select(ride.indexAt(timeAt(it.x, currentRange))) } }
                // Só o arrastar para os lados é do gráfico; para cima e para baixo continua a rolar o ecrã.
                .pointerInput(ride) {
                    detectHorizontalDragGestures(
                        onDragStart = { select(ride.indexAt(timeAt(it.x, currentRange))) },
                    ) { change, _ ->
                        change.consume()
                        select(ride.indexAt(timeAt(change.position.x, currentRange)))
                    }
                },
        ) {
            val left = LEFT.toPx()
            val top = 6.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val span = (range.last - range.first).coerceAtLeast(1L).toFloat()
            fun x(ms: Long) = left + (ms - range.first) / span * (size.width - left)
            fun y(v: Float) = bottom - (v - scale.min) / (scale.max - scale.min) * (bottom - top)

            // Linhas de fundo e valores do eixo.
            for (t in scale.ticks) {
                drawLine(GRID, Offset(left, y(t)), Offset(size.width, y(t)), 1f)
                val l = text.measure(format(t), label)
                drawText(l, topLeft = Offset(left - l.size.width - 6.dp.toPx(), y(t) - l.size.height / 2))
            }
            for ((f, ms) in listOf(0f to range.first, 0.5f to (range.first + range.last) / 2, 1f to range.last)) {
                val l = text.measure(formatDuration(ms), label)
                drawText(l, topLeft = Offset(left + (size.width - left - l.size.width) * f, size.height - l.size.height))
            }

            // Limite da deteção de quedas, por baixo dos dados.
            if (limit != null) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                drawLine(Color(0xFFAAAAAF), Offset(left, y(limit)), Offset(size.width, y(limit)), 1.5.dp.toPx(), pathEffect = dash)
                val l = text.measure("limite das quedas ${format(limit)}", label)
                drawText(l, topLeft = Offset(size.width - l.size.width, y(limit) - l.size.height))
            }

            // Uma volta tem muito mais pontos do que o ecrã tem píxeis. Em cada coluna fica
            // o menor e o maior valor, para um pico curto nunca desaparecer do gráfico.
            val path = Path()
            val first = (ride.indexAt(range.first) - 1).coerceAtLeast(0)
            val last = (ride.indexAt(range.last) + 1).coerceAtMost(ride.points.lastIndex)
            var started = false
            var column = Int.MIN_VALUE
            var lo = 0f; var hi = 0f; var loFirst = true
            var lastMs = 0L
            fun put(px: Float, v: Float) {
                if (started) path.lineTo(px, y(v)) else { path.moveTo(px, y(v)); started = true }
            }
            fun flush() {
                if (column == Int.MIN_VALUE) return
                val px = column.toFloat()
                put(px, if (loFirst) lo else hi)
                // Um ponto isolado também leva um traço mínimo, senão não se via.
                put(px + if (lo == hi) 0.01f else 0f, if (loFirst) hi else lo)
                column = Int.MIN_VALUE
            }
            for (i in first..last) {
                val v = values[i]
                val ms = ride.points[i].time - ride.startTime
                if (v == null || (started || column != Int.MIN_VALUE) && ms - lastMs > GAP_MS) { flush(); started = false }
                if (v == null) continue
                val c = x(ms).toInt()
                if (c != column) { flush(); column = c; lo = v; hi = v }
                else if (v < lo) { lo = v; loFirst = false }
                else if (v > hi) { hi = v; loFirst = true }
                lastMs = ms
            }
            flush()
            clipRect(left, 0f, size.width, size.height) {
                drawPath(path, LINE, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            // Ponto escolhido.
            if (selected != null) {
                val ms = ride.points[selected].time - ride.startTime
                if (ms in range) {
                    drawLine(Color.White, Offset(x(ms), top), Offset(x(ms), bottom), 1.dp.toPx())
                    values[selected]?.let {
                        drawCircle(Color(0xFF1C1C1E), 6.dp.toPx(), Offset(x(ms), y(it)))
                        drawCircle(Color.White, 4.dp.toPx(), Offset(x(ms), y(it)))
                    }
                }
            }
        }
    }
}

private val LEFT = 40.dp   // espaço para os valores do eixo

/** O momento da volta (ms desde o início) que corresponde a uma posição do dedo no gráfico. */
private fun PointerInputScope.timeAt(x: Float, range: LongRange): Long {
    val left = LEFT.toPx()
    val f = ((x - left) / (size.width - left)).coerceIn(0f, 1f)
    return range.first + ((range.last - range.first) * f.toDouble()).toLong()
}

private class Axis(val min: Float, val max: Float, val ticks: List<Float>)

/** Escolhe uma escala com números redondos. Null se não há nada para desenhar. */
private fun axis(values: List<Float>, limit: Float?, symmetric: Boolean): Axis? {
    if (values.isEmpty()) return null
    var lo = values.min()
    var hi = max(values.max(), limit ?: Float.NEGATIVE_INFINITY)
    if (symmetric) {
        hi = max(max(abs(lo), abs(hi)), 10f)
        return Axis(-hi, hi, niceStep(hi).let { s -> listOf(-floor(hi / s) * s, 0f, floor(hi / s) * s) })
    }
    // Só a altitude pode começar longe do zero; o resto lê-se melhor a partir de zero.
    if (lo >= 0 && lo < hi / 2) lo = 0f
    if (hi - lo < 1f) hi = lo + 1f
    val step = niceStep((hi - lo) / 2)
    val min = floor(lo / step) * step
    val max = ceil(hi / step) * step
    return Axis(min, max, generateSequence(min) { it + step }.takeWhile { it <= max + step / 100 }.toList())
}

/** 1, 2 ou 5 vezes uma potência de 10, o maior que não passe de [v]. */
private fun niceStep(v: Float): Float {
    val p = 10f.pow(floor(log10(v)))
    return p * when { v / p >= 5 -> 5f; v / p >= 2 -> 2f; else -> 1f }
}
