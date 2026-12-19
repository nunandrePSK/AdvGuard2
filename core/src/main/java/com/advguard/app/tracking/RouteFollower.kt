package com.advguard.app.tracking

import com.advguard.app.data.TrackPoint
import com.advguard.app.data.distanceMeters
import kotlin.math.cos

/** Onde estou em relação ao percurso a seguir. */
data class RouteProgress(
    val offRouteM: Double,     // distância à linha do percurso
    val remainingM: Double,    // quanto falta até ao fim, pela linha
    val alongM: Double,        // quanto já foi feito, pela linha
    val nearLat: Double = 0.0, // ponto da linha mais perto de mim
    val nearLon: Double = 0.0,
)

/**
 * Faz as contas de "estou na linha?" e "quanto falta?".
 * Usa uma projeção plana local, que é mais do que precisa à escala de alguns km.
 */
class RouteFollower(private val route: List<TrackPoint>) {

    /** Distância acumulada desde o início até cada ponto do percurso. */
    private val cumulative: DoubleArray = DoubleArray(route.size).also { c ->
        for (i in 1 until route.size) c[i] = c[i - 1] + distanceMeters(route[i - 1], route[i])
    }
    val totalM: Double get() = cumulative.lastOrNull() ?: 0.0

    fun progress(lat: Double, lon: Double): RouteProgress? {
        if (route.isEmpty()) return null
        if (route.size == 1) {
            val d = distanceMeters(lat, lon, route[0].lat, route[0].lon)
            return RouteProgress(d, d, 0.0, route[0].lat, route[0].lon)
        }
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(lat))

        var best = Double.MAX_VALUE
        var bestAlong = 0.0
        var nearLat = route[0].lat
        var nearLon = route[0].lon
        for (i in 0 until route.size - 1) {
            val a = route[i]
            val b = route[i + 1]
            // Coordenadas em metros, com origem no ponto a.
            val bx = (b.lon - a.lon) * mPerDegLon
            val by = (b.lat - a.lat) * mPerDegLat
            val px = (lon - a.lon) * mPerDegLon
            val py = (lat - a.lat) * mPerDegLat
            val len2 = bx * bx + by * by
            val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val dx = px - t * bx
            val dy = py - t * by
            val d2 = dx * dx + dy * dy
            if (d2 < best) {
                best = d2
                bestAlong = cumulative[i] + t * (cumulative[i + 1] - cumulative[i])
                nearLat = a.lat + t * (b.lat - a.lat)
                nearLon = a.lon + t * (b.lon - a.lon)
            }
        }
        return RouteProgress(
            offRouteM = kotlin.math.sqrt(best),
            remainingM = (totalM - bestAlong).coerceAtLeast(0.0),
            alongM = bestAlong,
            nearLat = nearLat,
            nearLon = nearLon,
        )
    }
}
