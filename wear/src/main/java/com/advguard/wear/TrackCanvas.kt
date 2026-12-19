package com.advguard.wear

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.advguard.app.data.TrackPoint
import kotlin.math.abs
import kotlin.math.cos

/**
 * "Mapa" simples para o relógio: sem imagens de fundo, só as linhas.
 * Azul = percurso a seguir, laranja = o que já fizeste, ponto branco = tu (com seta se estiveres a andar).
 * O norte está sempre para cima. Gasta muito menos bateria e memória do que um mapa a sério.
 */
@Composable
fun TrackCanvas(
    route: List<TrackPoint>?,
    track: List<TrackPoint>,
    lat: Double?,
    lon: Double?,
    bearing: Float?,
    radiusM: Int,
    offRoute: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val lat0 = lat ?: track.lastOrNull()?.lat ?: route?.firstOrNull()?.lat ?: return@Canvas
        val lon0 = lon ?: track.lastOrNull()?.lon ?: route?.firstOrNull()?.lon ?: return@Canvas
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(lat0))
        val pxPerM = (size.minDimension / 2f) / radiusM
        val c = center

        fun project(p: TrackPoint) = Offset(
            (c.x + (p.lon - lon0) * mPerDegLon * pxPerM).toFloat(),
            (c.y - (p.lat - lat0) * mPerDegLat * pxPerM).toFloat(),
        )

        // Círculo de escala: a borda do ecrã fica a "radiusM" metros de ti.
        drawCircle(Color(0xFF333333), radius = size.minDimension / 4f, style = Stroke(1.5f))

        route?.let { drawLine(it, ::project, if (offRoute) Color(0xFFEF5350) else Color(0xFF2979FF), 7f) }
        drawLine(track, ::project, Color(0xFFFF8F00), 5f)

        if (lat != null && lon != null) {
            if (bearing != null) {
                rotate(bearing, pivot = c) {
                    val arrow = Path().apply {
                        moveTo(c.x, c.y - 22f)
                        lineTo(c.x - 12f, c.y + 10f)
                        lineTo(c.x, c.y + 3f)
                        lineTo(c.x + 12f, c.y + 10f)
                        close()
                    }
                    drawPath(arrow, Color.White)
                }
            } else {
                drawCircle(Color.White, radius = 9f, center = c)
                drawCircle(Color(0xFFFF8F00), radius = 5f, center = c)
            }
        }
    }
}

/** Desenha uma linha, saltando pontos a menos de 2 píxeis uns dos outros (percursos grandes ficam leves). */
private fun DrawScope.drawLine(points: List<TrackPoint>, project: (TrackPoint) -> Offset, color: Color, width: Float) {
    if (points.size < 2) return
    val path = Path()
    var last: Offset? = null
    for (p in points) {
        val o = project(p)
        val l = last
        if (l == null) path.moveTo(o.x, o.y)
        else if (abs(o.x - l.x) + abs(o.y - l.y) < 2f) continue
        else path.lineTo(o.x, o.y)
        last = o
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
