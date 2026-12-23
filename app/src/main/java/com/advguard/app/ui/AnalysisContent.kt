package com.advguard.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.advguard.app.data.RideAnalysis
import com.advguard.app.data.TrackPoint
import com.advguard.app.tracking.formatDuration
import java.util.Locale
import kotlin.math.abs

private val PT = Locale.forLanguageTag("pt-PT")

/** Zoom dos gráficos: a volta toda ou uma janela à volta do ponto escolhido. */
private val ZOOMS = listOf(0L to "Volta toda", 10 * 60_000L to "10 min", 2 * 60_000L to "2 min")

/** Mapa do ecrã de análise: ponto escolhido, impactos e o troço que os gráficos mostram. */
typealias AnalysisMap = @Composable (marker: TrackPoint?, impacts: List<TrackPoint>, visible: List<TrackPoint>, modifier: Modifier) -> Unit

@Composable
fun AnalysisContent(
    name: String,
    ride: RideAnalysis,
    crashImpactG: Float,
    onBack: () -> Unit,
    onChangeMap: () -> Unit,
    map: AnalysisMap,
) {
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var window by rememberSaveable { mutableLongStateOf(0L) }   // 0 = volta toda
    var from by rememberSaveable { mutableLongStateOf(0L) }

    val whole = window == 0L || window >= ride.durationMs
    val range = if (whole) 0L..ride.durationMs else from..(from + window)

    fun elapsed(i: Int) = ride.points[i].time - ride.startTime

    fun centre(i: Int, w: Long) {
        from = (elapsed(i) - w / 2).coerceIn(0L, (ride.durationMs - w).coerceAtLeast(0L))
    }
    // Escolhido fora dos gráficos (máximos, impactos, setas): se não estiver à vista, a janela vai atrás.
    fun goTo(i: Int) {
        selected = i
        if (!whole && elapsed(i) !in range) centre(i, window)
    }

    val impactPoints = remember(ride) { ride.impacts.map { ride.points[it] } }
    // Com zoom, o troço que está nos gráficos aparece destacado no mapa.
    val visible = remember(ride, range) {
        if (whole) emptyList() else ride.points.subList(ride.indexAt(range.first), ride.indexAt(range.last) + 1)
    }

    val mapBox: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            map(selected?.let { ride.points[it] }, impactPoints, visible, Modifier.fillMaxSize())
            SmallFloatingActionButton(onClick = onChangeMap, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(Icons.Filled.Layers, contentDescription = "Mudar mapa")
            }
        }
    }

    val details: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Readout(ride, selected, onStep = { d -> goTo(((selected ?: 0) + d).coerceIn(0, ride.points.lastIndex)) })
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Summary(ride, ::goTo)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((w, label) in ZOOMS) {
                        if (w >= ride.durationMs) continue
                        FilterChip(
                            selected = window == w,
                            onClick = {
                                if (w != 0L) centre(selected ?: ride.indexAt((range.first + range.last) / 2), w)
                                window = w
                            },
                            label = { Text(label) },
                        )
                    }
                }

                val chart: @Composable (String, List<Float?>, (Float) -> String, Float?, Boolean) -> Unit =
                    { title, values, format, limit, symmetric ->
                        TimeChart(
                            title = title, ride = ride, values = values, range = range, selected = selected,
                            format = format, limit = limit, symmetric = symmetric, onSelect = { selected = it },
                        )
                    }
                chart("Velocidade (km/h)", ride.speedKmh, { num(it, 0) }, null, false)
                if (ride.hasMotion) {
                    chart("Inclinação lateral (E esquerda, D direita)", ride.leanDeg, ::lean, null, true)
                    chart("Impactos (g)", ride.peakG, { num(it, 1) }, crashImpactG, false)
                    chart("Trepidação (g)", ride.vibrationG, { num(it, 1) }, null, false)
                    chart("Subida e descida (graus)", ride.pitchDeg, { num(it, 0) + "°" }, null, true)
                }
                chart("Altitude (m)", ride.altitudeM, { num(it, 0) }, null, false)

                if (ride.hasMotion) Impacts(ride, selected, ::goTo)
                else Text(
                    "Esta volta não tem inclinação nem impactos: só ficam gravados nas voltas feitas com o telemóvel a partir da versão 0.4.",
                    color = Color.Gray, fontSize = 14.sp,
                )
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            Text(name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
                mapBox(Modifier.weight(0.4f).fillMaxHeight())
                details(Modifier.weight(0.6f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                mapBox(Modifier.fillMaxWidth().weight(0.36f))
                details(Modifier.fillMaxWidth().weight(0.64f))
            }
        }
    }
}

/** Faixa sempre à vista com todos os valores do ponto escolhido, e setas para andar ponto a ponto. */
@Composable
private fun Readout(ride: RideAnalysis, selected: Int?, onStep: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF2C2C30)).height(56.dp),   // altura fixa: os gráficos não podem fugir debaixo do dedo
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected == null) {
            Text(
                "Passa o dedo num gráfico para veres o que aconteceu em cada sítio.",
                color = Color.LightGray, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 14.dp),
            )
            return@Row
        }
        IconButton(onClick = { onStep(-1) }) { Icon(Icons.Filled.ChevronLeft, "Ponto anterior", tint = Color.White) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val p = ride.points[selected]
            Text(
                listOfNotNull(
                    formatDuration(p.time - ride.startTime),
                    num(ride.distanceM[selected].toFloat() / 1000, 1) + " km",
                    ride.speedKmh[selected]?.let { num(it, 0) + " km/h" },
                    p.alt?.let { num(it.toFloat(), 0) + " m" },
                ).joinToString(" · "),
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
            p.motion?.let { m ->
                Text(
                    "Incl. ${lean(m.leanDeg)} · ${if (m.pitchDeg < 0) "▼" else "▲"} ${num(abs(m.pitchDeg), 0)}° · " +
                        "pico ${num(m.peakG, 1)} g · trep. ${num(m.vibrationG, 1)} g",
                    color = Color.LightGray, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = { onStep(1) }) { Icon(Icons.Filled.ChevronRight, "Ponto seguinte", tint = Color.White) }
    }
}

/** Números da volta. Tocar num máximo mostra onde foi. */
@Composable
private fun Summary(ride: RideAnalysis, goTo: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("Distância", num((ride.distanceM.last() / 1000).toFloat(), 1) + " km", Modifier.weight(1f))
        Tile("Tempo", formatDuration(ride.durationMs), Modifier.weight(1f))
        Tile("Média a andar", num(ride.movingAverageKmh.toFloat(), 0) + " km/h", Modifier.weight(1f))
    }
    val maxima = buildList {
        ride.maxSpeed?.let { add(Triple("Máx. km/h", num(ride.speedKmh[it]!!, 0), it)) }
        ride.maxLeanLeft?.let { add(Triple("Máx. esq.", num(abs(ride.leanDeg[it]!!), 0) + "°", it)) }
        ride.maxLeanRight?.let { add(Triple("Máx. dir.", num(ride.leanDeg[it]!!, 0) + "°", it)) }
        ride.maxPeakG?.let { add(Triple("Impacto", num(ride.peakG[it]!!, 1) + " g", it)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, value, i) in maxima) Tile(label, value, Modifier.weight(1f)) { goTo(i) }
    }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier, onClick: (() -> Unit)? = null) {
    Column(
        modifier.background(if (onClick != null) Color(0xFF2C2C30) else Color(0xFF1C1C1E), RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = Color.Gray, fontSize = 12.sp, maxLines = 1)
        Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Lista das pancadas mais fortes, as mesmas que estão a vermelho no mapa. */
@Composable
private fun Impacts(ride: RideAnalysis, selected: Int?, goTo: (Int) -> Unit) {
    Text("Impactos mais fortes", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    if (ride.impacts.isEmpty()) {
        Text("Nenhum acima de ${num(RideAnalysis.IMPACT_G, 1)} g.", color = Color.Gray, fontSize = 14.sp)
        return
    }
    for (i in ride.impacts) {
        Row(
            Modifier.fillMaxWidth()
                .background(if (i == selected) Color(0xFF3A3A40) else Color(0xFF1C1C1E), RoundedCornerShape(10.dp))
                .clickable { goTo(i) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(num(ride.peakG[i]!!, 1) + " g", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                listOfNotNull(
                    formatDuration(ride.points[i].time - ride.startTime),
                    num((ride.distanceM[i] / 1000).toFloat(), 1) + " km",
                    ride.speedKmh[i]?.let { "a " + num(it, 0) + " km/h" },
                ).joinToString(" · "),
                color = Color.Gray, fontSize = 15.sp,
            )
        }
    }
}

private fun num(v: Float, decimals: Int): String = String.format(PT, "%.${decimals}f", v).let { if (it.trimStart('-').all { c -> c == '0' || c == ',' }) it.trimStart('-') else it }

private fun lean(deg: Float): String {
    val n = num(abs(deg), 0)
    return when {
        n == "0" -> "0°"
        deg < 0 -> "E $n°"
        else -> "D $n°"
    }
}
