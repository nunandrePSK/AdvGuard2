package com.advguard.app.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Resultado de ler um GPX: nome (se o ficheiro tiver) e pontos. */
data class GpxTrack(val name: String?, val points: List<TrackPoint>)

/**
 * Lê ficheiros GPX de qualquer app (Wikiloc, Strava, Garmin, a AdvGuard antiga...).
 * Aceita percursos (trkpt), rotas (rtept) e, se não houver nenhum, pontos soltos (wpt).
 */
object GpxReader {

    fun read(input: InputStream): GpxTrack {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        val trk = mutableListOf<TrackPoint>()
        val rte = mutableListOf<TrackPoint>()
        val wpt = mutableListOf<TrackPoint>()
        var name: String? = null
        var depthInPoint = false
        var lat = 0.0
        var lon = 0.0
        var ele: Double? = null
        var time: Long? = null
        var pointTag = ""
        var text = StringBuilder()
        val path = ArrayDeque<String>()

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    path.addLast(tag)
                    text = StringBuilder()
                    if (tag == "trkpt" || tag == "rtept" || tag == "wpt") {
                        depthInPoint = true
                        pointTag = tag
                        lat = number(parser.getAttributeValue(null, "lat")) ?: Double.NaN
                        lon = number(parser.getAttributeValue(null, "lon")) ?: Double.NaN
                        ele = null
                        time = null
                    }
                }
                XmlPullParser.TEXT -> text.append(parser.text)
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    val value = text.toString().trim()
                    path.removeLastOrNull()
                    when {
                        depthInPoint && tag == "ele" -> ele = number(value)
                        depthInPoint && tag == "time" -> time = parseTime(value)
                        tag == pointTag && depthInPoint -> {
                            depthInPoint = false
                            if (!lat.isNaN() && !lon.isNaN()) {
                                val p = TrackPoint(time ?: 0L, lat, lon, ele, null, null)
                                when (tag) {
                                    "trkpt" -> trk += p
                                    "rtept" -> rte += p
                                    else -> wpt += p
                                }
                            }
                        }
                        tag == "name" && name == null && !depthInPoint &&
                            (path.lastOrNull() == "trk" || path.lastOrNull() == "metadata" || path.lastOrNull() == "rte") ->
                            name = value.takeIf { it.isNotEmpty() }
                    }
                    text = StringBuilder()
                }
            }
        }

        val points = when {
            trk.isNotEmpty() -> trk
            rte.isNotEmpty() -> rte
            else -> wpt
        }
        return GpxTrack(name, fillMissingTimes(points))
    }

    /** A app antiga escrevia números com vírgula decimal (definições em português). */
    private fun number(s: String?): Double? = s?.trim()?.replace(',', '.')?.toDoubleOrNull()

    private fun parseTime(s: String): Long? = runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(s.removeSuffix("Z")).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()

    /** Percursos sem hora (rotas planeadas) ficam com horas seguidas, só para manter a ordem. */
    private fun fillMissingTimes(points: List<TrackPoint>): List<TrackPoint> {
        if (points.all { it.time > 0 }) return points
        val base = System.currentTimeMillis()
        return points.mapIndexed { i, p -> if (p.time > 0) p else p.copy(time = base + i) }
    }
}
