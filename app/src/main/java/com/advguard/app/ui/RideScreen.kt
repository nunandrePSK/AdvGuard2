package com.advguard.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.advguard.app.data.Odometer
import com.advguard.app.cloud.Cloud
import com.advguard.app.tracking.FollowMode
import com.advguard.app.tracking.FollowState
import androidx.compose.material.icons.automirrored.filled.Undo
import org.maplibre.android.camera.CameraPosition
import com.advguard.app.data.OdometerValues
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LayersClear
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
import androidx.compose.runtime.mutableIntStateOf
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
private const val RECENTER_DELAY_MS = 8_000L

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
    menuVisible: Boolean,
    onToggleMenu: () -> Unit,
    following: FollowState?,
    onBacktrack: () -> Unit,
    onStopFollow: () -> Unit,
    onClearMap: () -> Unit,
) {
    val odo by Odometer.values.collectAsStateWithLifecycle()
    val friends by Cloud.friends.collectAsStateWithLifecycle()
    var style by rememberSaveable { mutableStateOf(MapStyle.STREETS) }
    var follow by rememberSaveable { mutableStateOf(true) }
    // Ao começar a seguir um percurso, centra em mim e aproxima (em vez de mostrar o percurso todo de longe).
    var zoomKick by remember { mutableIntStateOf(0) }
    val followingName = following?.name
    LaunchedEffect(followingName) {
        if (followingName != null) { follow = true; zoomKick++ }
    }
    var labelHidden by remember(viewedName) { mutableStateOf(false) }

    // Zoom ao seguir: ~500 m de raio parado (como a app antiga), ~200 m a gravar.
    val followZoom = if (state.recording) ZOOM_RECORDING else ZOOM_IDLE
    LaunchedEffect(state.recording) { if (state.recording) follow = true }

    // A gravar, se arrastares o mapa ele volta a centrar sozinho alguns segundos
    // depois de largares, mantendo o zoom que escolheste.
    var lastGesture by remember { mutableLongStateOf(0L) }

    // Zoom e posição do mapa guardados aqui, fora do mapa, para sobreviverem a rodar o ecrã.
    var savedCamera by rememberSaveable { mutableStateOf<CameraPosition?>(null) }
    LaunchedEffect(follow, state.recording, lastGesture) {
        if (!follow && state.recording) {
            delay(RECENTER_DELAY_MS)
            follow = true
        }
    }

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
                    viewed = following?.route ?: viewed,
                    friends = friends,
                    fitToRoute = following == null,
                    follow = follow,
                    followZoom = followZoom,
                    zoomKick = zoomKick,
                    hasLocationPermission = hasLocationPermission,
                    onFollowChanged = { follow = it },
                    onUserGesture = { lastGesture = System.currentTimeMillis() },
                    savedCamera = savedCamera,
                    onCameraSaved = { savedCamera = it },
                    modifier = Modifier.fillMaxSize(),
                )
                Column(
                    Modifier.align(Alignment.TopEnd).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SmallFloatingActionButton(onClick = { style = style.next() }) {
                        Icon(Icons.Filled.Layers, contentDescription = "Mudar mapa")
                    }
                    SmallFloatingActionButton(onClick = onToggleMenu) {
                        Icon(
                            if (menuVisible) Icons.Filled.Fullscreen else Icons.Filled.FullscreenExit,
                            contentDescription = if (menuVisible) "Esconder menu" else "Mostrar menu",
                        )
                    }
                    SmallFloatingActionButton(onClick = { follow = !follow }) {
                        Icon(
                            if (follow) Icons.Filled.MyLocation else Icons.Outlined.LocationSearching,
                            contentDescription = "Seguir posição",
                        )
                    }
                    // Limpar do mapa o percurso que estou a ver ou a seguir.
                    if (following != null || viewed.isNotEmpty()) {
                        SmallFloatingActionButton(onClick = onClearMap) {
                            Icon(Icons.Filled.LayersClear, contentDescription = "Limpar mapa")
                        }
                    }
                    // Voltar para trás pelo próprio rasto: só faz sentido a gravar e sem outro percurso.
                    if (state.recording && following == null && state.points.size >= 2) {
                        SmallFloatingActionButton(onClick = onBacktrack, containerColor = Color(0xFF2979FF)) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Voltar para trás")
                        }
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
                if (following != null) {
                    FollowBanner(following, state.recording, onStopFollow, Modifier.align(Alignment.BottomCenter))
                } else if (viewedName != null && !labelHidden) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).padding(12.dp)
                            .background(Color(0xCC2979FF), RoundedCornerShape(20.dp))
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(viewedName, color = Color.White, fontSize = 14.sp)
                        // O X só esconde esta etiqueta; para tirar a linha do mapa usa-se o botão "Limpar mapa".
                        androidx.compose.material3.IconButton(onClick = { labelHidden = true }) {
                            Icon(Icons.Filled.Close, contentDescription = "Esconder", tint = Color.White)
                        }
                    }
                }
            }
        }
        val elapsed = if (state.recording) now - state.startTime else 0L
        val panel: @Composable (Modifier) -> Unit = { m ->
            StatsPanel(state, odo, elapsed, landscape, onStart, onStop, m)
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
    odo: OdometerValues,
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
    val refill = String.format(pt, "%.1f", odo.sinceRefillM / 1000)
    val total = String.format(pt, "%.1f", odo.totalM / 1000)
    var confirmRefill by remember { mutableStateOf(false) }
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(
                "Desde atestar", refill, Modifier.weight(1f), compact = compact,
                icon = Icons.Filled.LocalGasStation, onClick = { confirmRefill = true },
            )
            Stat("Total (km)", total, Modifier.weight(1f), compact = compact)
        }
        // Inclinómetro: em paisagem ocupa o espaço que sobrar; em retrato tem altura fixa.
        if (landscape) {
            Inclinometer(state.recording, Modifier.fillMaxWidth().weight(1f).heightIn(max = 90.dp), compact = true)
        } else {
            Inclinometer(state.recording, Modifier.fillMaxWidth().height(80.dp))
        }
        Text(
            when {
                !state.recording -> "Pronto a gravar"
                state.crashDetection -> "GPS $gps · quedas ativas"
                else -> "GPS $gps"
            },
            color = Color.Gray, fontSize = if (compact) 11.sp else 13.sp,
        )
        RecordButton(state.recording, compact, onStart, onStop)
    }

    if (confirmRefill) {
        AlertDialog(
            onDismissRequest = { confirmRefill = false },
            title = { Text("Atestaste?") },
            text = { Text("O contador \"Desde atestar\" volta a zero. Estava em $refill km.") },
            confirmButton = {
                TextButton(onClick = { Odometer.resetRefill(); confirmRefill = false }) { Text("Pôr a zero") }
            },
            dismissButton = { TextButton(onClick = { confirmRefill = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Stat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    compact: Boolean = false,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth()
            .background(
                if (onClick != null) Color(0xFF2C2C30) else Color(0xFF1C1C1E),
                RoundedCornerShape(10.dp),
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = if (compact) 3.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Color(0xFFFF8F00), modifier = Modifier.size(if (compact) 14.dp else 16.dp))
                Spacer(Modifier.width(4.dp))
                Text(label, color = Color.Gray, fontSize = if (compact) 11.sp else 13.sp, maxLines = 1)
            }
        } else
        Text(label, color = Color.Gray, fontSize = if (compact) 11.sp else 13.sp, maxLines = 1)
        Text(
            value, color = Color.White,
            fontSize = when {
                compact && big -> 30.sp
                compact -> 22.sp
                big -> 52.sp
                else -> 34.sp
            },
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun RecordButton(recording: Boolean, compact: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
    Button(
        onClick = if (recording) onStop else onStart,
        modifier = Modifier.fillMaxWidth().height(if (compact) 52.dp else 64.dp),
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

/** Faixa em baixo do mapa com o percurso que estou a seguir. */
@Composable
private fun FollowBanner(f: FollowState, recording: Boolean, onStop: () -> Unit, modifier: Modifier) {
    val pt = Locale.forLanguageTag("pt-PT")
    val p = f.progress
    val bg = if (f.offRoute) Color(0xEED32F2F) else Color(0xDD2979FF)
    val title = if (f.mode == FollowMode.BACKTRACK) "A voltar ao início" else f.name
    val detail = when {
        !recording -> "Começa a gravar para ativar o alarme"
        p == null -> "À espera do GPS…"
        f.offRoute -> String.format(pt, "FORA DO PERCURSO · %.0f m da linha", p.offRouteM)
        else -> String.format(pt, "Faltam %.1f km", p.remainingM / 1000)
    }
    Row(
        modifier.padding(12.dp).background(bg, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f, fill = false)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(detail, color = Color.White, fontSize = if (f.offRoute) 16.sp else 14.sp, fontWeight = if (f.offRoute) FontWeight.Bold else FontWeight.Normal)
        }
        androidx.compose.material3.IconButton(onClick = onStop) {
            Icon(Icons.Filled.Close, contentDescription = "Deixar de seguir", tint = Color.White)
        }
    }
}
