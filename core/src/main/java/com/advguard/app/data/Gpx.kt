package com.advguard.app.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Converte um percurso para GPX, o formato que quase todas as apps e GPS aceitam. */
object Gpx {
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    fun write(name: String, points: List<TrackPoint>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<gpx version="1.1" creator="AdvGuard" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        append("  <trk>\n    <name>").append(escape(name)).append("</name>\n    <trkseg>\n")
        for (p in points) {
            append("""      <trkpt lat="${p.lat}" lon="${p.lon}">""")
            p.alt?.let { append("<ele>").append(it).append("</ele>") }
            append("<time>").append(iso.format(Date(p.time))).append("</time>")
            append("</trkpt>\n")
        }
        append("    </trkseg>\n  </trk>\n</gpx>\n")
    }

    private fun escape(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
