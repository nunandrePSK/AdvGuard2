package com.advguard.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.advguard.app.data.TrackPoint
import com.advguard.app.tracking.TrackingState
import com.advguard.app.tracking.formatDuration
import kotlinx.coroutines.delay
import java.util.Locale

private const val ZOOM_IDLE = 15.5
private const val ZOOM_RECORDING = 17.0

/** Ecrã principal: mapa + painel com números grandes, pensado para o guiador. */
@Composable
fun RideScreen(
    state: TrackingState,
    viewed: List<TrackPoint>,
    viewedName: String?,
    hasLocationPermission: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onClearViewed: () -> Unit,
) {
    var style by rememberSaveable { mutableStateOf(MapStyle.STREETS) }
    var follow by rememberSaveable { mutableStateOf(true) }

    // Zoom ao seguir: ~500 m de raio parado (como a app antiga), ~200 m a gravar.
    val followZoom = if (state.recording) ZOOM_RECORDING else ZOOM_IDLE
    LaunchedEffect(state.recording) { if (state.recording) follow = true }

    // Relógio para o tempo decorrido.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.recording) {
        while (state.recording) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val map: @Composable (Modifier) -> Unit = { m ->
            Box(m) {
                TrackMap(
                    style = style,
                    recording = state.points,
                    viewed = viewed,
                    follow = follow,
                    followZoom = followZoom,
                    hasLocationPermission = hasLocationPermission,
                    onFollowChanged = { follow = it },
                    modifier = Modifier.fillMaxSize(),
                )
                Column(
                    Modifier.align(Alignment.TopEnd).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SmallFloatingActionButton(onClick = { style = style.next() }) {
                        Icon(Icons.Filled.Layers, contentDescription = "Mudar mapa")
                    }
                    SmallFloatingActionButton(onClick = { follow = !follow }) {
                        Icon(
                            if (follow) Icons.Filled.MyLocation else Icons.Outlined.LocationSearching,
                            contentDescription = "Seguir posição",
                        )
                    }
                }
                Text(
                    style.label,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                        .background(Color(0x99000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                if (viewedName != null) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).padding(12.dp)
                            .background(Color(0xCC2979FF), RoundedCornerShape(20.dp))
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(viewedName, color = Color.White, fontSize = 14.sp)
                        androidx.compose.material3.IconButton(onClick = onClearViewed) {
                            Icon(Icons.Filled.Close, contentDescription = "Esconder", tint = Color.White)
                        }
                    }
                }
            }
        }
        val elapsed = if (state.recording) now - state.startTime else 0L
        val panel: @Composable (Modifier) -> Unit = { m ->
            StatsPanel(state, elapsed, landscape, onStart, onStop, m)
        }

        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                panel(Modifier.width(300.dp).fillMaxHeight())
                map(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                panel(Modifier.fillMaxWidth())
                map(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun StatsPanel(
    state: TrackingState,
    elapsedMs: Long,
    landscape: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier,
) {
    val pt = Locale.forLanguageTag("pt-PT")
    val speed = String.format(pt, "%.0f", state.speedKmh)
    val dist = String.format(pt, "%.2f", state.distanceM / 1000)
    val alt = state.altitudeM?.let { String.format(pt, "%.0f", it) } ?: "--"
    val gps = state.accuracyM?.let { String.format(pt, "±%.0f m", it) } ?: "sem GPS"

    Column(
        modifier.background(Color.Black).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val compact = landscape
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("km/h", speed, Modifier.weight(1f), big = true, compact = compact)
            Stat("Tempo", formatDuration(elapsedMs), Modifier.weight(1f), compact = compact)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("Distância (km)", dist, Modifier.weight(1f), compact = compact)
            Stat("Altitude (m)", alt, Modifier.weight(1f), compact = compact)
        }
        if (landscape) Spacer(Modifier.weight(1f))
        Text(
            if (state.recording) "GPS $gps" else "Pronto a gravar",
            color = Color.Gray, fontSize = 13.sp,
        )
        RecordButton(state.recording, onStart, onStop)
    }
}

@Composable
private fun Stat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    compact: Boolean = false,
) {
    Column(
        modifier.fillMaxWidth()
            .background(Color(0xFF1C1C1E), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = Color.Gray, fontSize = if (compact) 11.sp else 13.sp, maxLines = 1)
        Text(
            value, color = Color.White,
            fontSize = when {
                compact && big -> 36.sp
                compact -> 26.sp
                big -> 52.sp
                else -> 34.sp
            },
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun RecordButton(recording: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
    Button(
        onClick = if (recording) onStop else onStart,
        modifier = Modifier.fillMaxWidth().height(64.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (recording) Color(0xFFD32F2F) else Color(0xFF2E7D32),
        ),
    ) {
        Icon(
            if (recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
            contentDescription = null, modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(if (recording) "Parar" else "Gravar", fontSize = 22.sp, style = MaterialTheme.typography.titleLarge)
    }
}
