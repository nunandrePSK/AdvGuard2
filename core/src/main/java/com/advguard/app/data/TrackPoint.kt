package com.advguard.app.data

import kotlin.math.atan2

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Um ponto GPS gravado. */
data class TrackPoint(
    val time: Long,        // epoch em milissegundos
    val lat: Double,
    val lon: Double,
    val alt: Double?,      // metros
    val speed: Float?,     // m/s
    val accuracy: Float?,  // metros
) {
    fun toCsv(): String = listOf(
        time, lat, lon, alt ?: "", speed ?: "", accuracy ?: ""
    ).joinToString(",")

    companion object {
        fun fromCsv(line: String): TrackPoint? {
            val p = line.split(",")
            if (p.size < 3) return null
            return runCatching {
                TrackPoint(
                    time = p[0].toLong(),
                    lat = p[1].toDouble(),
                    lon = p[2].toDouble(),
                    alt = p.getOrNull(3)?.toDoubleOrNull(),
                    speed = p.getOrNull(4)?.toFloatOrNull(),
                    accuracy = p.getOrNull(5)?.toFloatOrNull(),
                )
            }.getOrNull()
        }
    }
}

/** Distância em metros entre dois pontos (fórmula de Haversine). */
fun distanceMeters(a: TrackPoint, b: TrackPoint): Double =
    distanceMeters(a.lat, a.lon, b.lat, b.lon)

fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val h = sin(dLat / 2).let { it * it } +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
    return 2 * r * atan2(sqrt(h), sqrt(1 - h))
}

fun List<TrackPoint>.totalDistance(): Double =
    zipWithNext().sumOf { (a, b) -> distanceMeters(a, b) }

/** Direção (0 = norte, 90 = este) de um ponto para outro, em graus. */
fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dl = Math.toRadians(lon2 - lon1)
    val y = sin(dl) * cos(p2)
    val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
}

/** "N", "NE", "E"... a partir de uma direção em graus. */
fun compassName(deg: Double): String =
    listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")[(((deg % 360) + 360 + 22.5) / 45).toInt() % 8]
