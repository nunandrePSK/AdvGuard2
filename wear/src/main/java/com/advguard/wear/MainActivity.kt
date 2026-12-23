package com.advguard.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.advguard.app.data.TrackStore
import com.advguard.app.data.TrackSummary
import com.advguard.app.data.bearingDegrees
import com.advguard.app.data.compassName
import com.advguard.app.sync.WearSync
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private enum class Screen { HOME, MAP, TRACKS, TRACK, SETTINGS }

private val Orange = Color(0xFFFF8F00)
private val Red = Color(0xFFC62828)
private val Blue = Color(0xFF1565C0)
private val pt = Locale.forLanguageTag("pt-PT")

class MainActivity : ComponentActivity() {

    private lateinit var store: TrackStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = TrackStore(this)
        setContent { MaterialTheme { App() } }
    }

    @Composable
    private fun App() {
        val state by WatchRepository.state.collectAsStateWithLifecycle()
        var screen by rememberSaveable { mutableStateOf(if (state.recording) Screen.MAP else Screen.HOME) }
        var selected by remember { mutableStateOf<TrackSummary?>(null) }
        var pendingStart by remember { mutableStateOf(false) }

        val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (pendingStart && hasLocation()) {
                WatchTrackingService.start(this)
                screen = Screen.MAP
            } else if (pendingStart) {
                toast("Sem acesso à localização")
            }
            pendingStart = false
        }

        fun startRecording() {
            if (hasLocation()) {
                WatchTrackingService.start(this)
                screen = Screen.MAP
            } else {
                pendingStart = true
                permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS))
            }
        }

        BackHandler(enabled = screen != Screen.HOME) {
            screen = when (screen) {
                Screen.TRACK -> Screen.TRACKS
                Screen.SETTINGS -> if (state.recording) Screen.MAP else Screen.HOME
                else -> Screen.HOME
            }
        }

        when (screen) {
            Screen.HOME -> HomeScreen(
                recording = state.recording,
                onRecord = { startRecording() },
                onMap = { screen = Screen.MAP },
                onTracks = { screen = Screen.TRACKS },
                onSettings = { screen = Screen.SETTINGS },
            )
            Screen.MAP -> MapScreen(
                state = state,
                onStop = { WatchTrackingService.stop(this); screen = Screen.HOME },
                onBacktrack = { WatchRepository.startFollow("Voltar ao início", state.points.reversed(), backtrack = true) },
                onStopFollow = { WatchRepository.stopFollow() },
                onSettings = { screen = Screen.SETTINGS },
                onHome = { screen = Screen.HOME },
            )
            Screen.TRACKS -> TracksScreen(onOpen = { selected = it; screen = Screen.TRACK })
            Screen.TRACK -> selected?.let { t ->
                TrackDetail(
                    t = t,
                    onFollow = { reverse ->
                        val pts = store.load(t.id).let { if (reverse) it.reversed() else it }
                        WatchRepository.startFollow(t.name, pts)
                        if (state.recording) screen = Screen.MAP else startRecording()
                    },
                    onSend = { sendToPhone(t) },
                    onDelete = { store.delete(t.id); screen = Screen.TRACKS },
                )
            } ?: run { screen = Screen.TRACKS }
            Screen.SETTINGS -> SettingsScreen()
        }
    }

    // ---------- Ecrã inicial ----------

    @Composable
    private fun HomeScreen(recording: Boolean, onRecord: () -> Unit, onMap: () -> Unit, onTracks: () -> Unit, onSettings: () -> Unit) {
        val listState = rememberScalingLazyListState()
        ScalingLazyColumn(Modifier.fillMaxSize().background(Color.Black), state = listState) {
            item { Text("AdvGuard", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Orange) }
            item {
                if (recording) WideButton("Ver gravação", "A gravar…", Orange, onMap)
                else WideButton("Gravar", "Começa a gravar o percurso", Orange, onRecord)
            }
            item { WideButton("Percursos", "Seguir ou enviar", null, onTracks) }
            item { WideButton("Definições", "GPS, alarme", null, onSettings) }
        }
    }

    // ---------- Gravação / seguir ----------

    @Composable
    private fun MapScreen(
        state: WatchState,
        onStop: () -> Unit,
        onBacktrack: () -> Unit,
        onStopFollow: () -> Unit,
        onSettings: () -> Unit,
        onHome: () -> Unit,
    ) {
        val radii = listOf(100, 250, 500, 1000, 2500)
        var radiusIdx by rememberSaveable { mutableIntStateOf(1) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var confirmStop by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
        LaunchedEffect(confirmStop) { if (confirmStop) { delay(4000); confirmStop = false } }

        val screenH = LocalConfiguration.current.screenHeightDp.dp
        val follow = state.follow

        // Primeiro "ecrã" é o mapa; deslizando para cima aparecem os botões.
        LazyColumn(Modifier.fillMaxSize().background(Color.Black)) {
            item {
                Box(Modifier.fillMaxWidth().height(screenH)) {
                    TrackCanvas(
                        route = follow?.route,
                        track = state.points,
                        lat = state.lat, lon = state.lon, bearing = state.bearing,
                        radiusM = radii[radiusIdx],
                        offRoute = follow?.offRoute == true,
                        modifier = Modifier.fillMaxSize().clickable { radiusIdx = (radiusIdx + 1) % radii.size },
                    )
                    Column(
                        Modifier.align(Alignment.TopCenter).padding(top = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            if (state.recording) formatDuration(now - state.startTime) else "Parado",
                            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White,
                        )
                        Text(String.format(pt, "%.2f km", state.distanceM / 1000), fontSize = 14.sp, color = Orange)
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp, start = 30.dp, end = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val p = follow?.progress
                        when {
                            state.lat == null -> Text("À procura de GPS…", fontSize = 13.sp, color = Color.Gray)
                            follow != null && p != null && follow.offRoute -> {
                                val dir = compassName(bearingDegrees(state.lat, state.lon ?: 0.0, p.nearLat, p.nearLon))
                                Text("FORA: ${p.offRouteM.toInt()} m · $dir", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFEF5350))
                            }
                            follow != null && p != null ->
                                Text(String.format(pt, "Faltam %.1f km", p.remainingM / 1000), fontSize = 14.sp, color = Color(0xFF64B5F6))
                            else -> Text(
                                "raio ${radii[radiusIdx]} m" + (state.accuracyM?.let { " · ±${it.toInt()} m" } ?: ""),
                                fontSize = 12.sp, color = Color.Gray,
                            )
                        }
                    }
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (follow != null) {
                        Text(follow.name, fontSize = 13.sp, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        WideButton("Deixar de seguir", null, null, onStopFollow)
                    } else if (state.recording && state.points.size >= 2) {
                        WideButton("Voltar ao início", "Pelo caminho que fizeste", Blue, onBacktrack)
                    }
                    if (state.recording) {
                        WideButton(
                            if (confirmStop) "Toca para confirmar" else "Parar gravação",
                            null, Red,
                        ) { if (confirmStop) onStop() else confirmStop = true }
                    }
                    WideButton("Definições", null, null, onSettings)
                    WideButton("Menu", null, null, onHome)
                }
            }
        }
    }

    // ---------- Lista de percursos ----------

    @Composable
    private fun TracksScreen(onOpen: (TrackSummary) -> Unit) {
        val changes by TrackStore.changes.collectAsStateWithLifecycle()
        var tracks by remember { mutableStateOf<List<TrackSummary>?>(null) }
        LaunchedEffect(changes) { tracks = store.list() }
        val listState = rememberScalingLazyListState()
        ScalingLazyColumn(Modifier.fillMaxSize().background(Color.Black), state = listState) {
            item { Text("Percursos", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            val list = tracks
            if (list != null && list.isEmpty()) item {
                Text(
                    "Ainda não há percursos.\nNo telemóvel: Percursos ⋮ Enviar para o relógio.",
                    fontSize = 13.sp, color = Color.Gray, textAlign = TextAlign.Center,
                )
            }
            if (list != null) items(list) { t ->
                val origin = if (t.id.startsWith(TrackStore.PREFIX_IMPORTED)) "Do telemóvel · " else ""
                WideButton(t.name, origin + String.format(pt, "%.1f km", t.distanceM / 1000), null) { onOpen(t) }
            }
        }
    }

    @Composable
    private fun TrackDetail(t: TrackSummary, onFollow: (Boolean) -> Unit, onSend: () -> Unit, onDelete: () -> Unit) {
        var confirmDelete by remember { mutableStateOf(false) }
        val listState = rememberScalingLazyListState()
        ScalingLazyColumn(Modifier.fillMaxSize().background(Color.Black), state = listState) {
            item { Text(t.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2) }
            item {
                Text(
                    String.format(pt, "%.2f km · %s", t.distanceM / 1000, TrackStore.displayName(t.startTime)),
                    fontSize = 12.sp, color = Color.Gray,
                )
            }
            item { WideButton("Seguir", "Do início ao fim", Blue) { onFollow(false) } }
            item { WideButton("Seguir ao contrário", "Do fim para o início", null) { onFollow(true) } }
            item { WideButton("Enviar ao telemóvel", null, null, onSend) }
            item {
                WideButton(if (confirmDelete) "Toca para apagar" else "Apagar", null, if (confirmDelete) Red else null) {
                    if (confirmDelete) onDelete() else confirmDelete = true
                }
            }
        }
    }

    // ---------- Definições ----------

    @Composable
    private fun SettingsScreen() {
        val c by WearSettings.config.collectAsStateWithLifecycle()
        val listState = rememberScalingLazyListState()
        ScalingLazyColumn(Modifier.fillMaxSize().background(Color.Black), state = listState) {
            item { Text("Definições", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            item {
                WideButton("GPS: a cada ${c.gpsIntervalSec} s", gpsHint(c.gpsIntervalSec), null) {
                    WearSettings.update { it.copy(gpsIntervalSec = WearSettings.next(WearSettings.gpsIntervals, it.gpsIntervalSec)) }
                }
            }
            item {
                WideButton("Alarme a ${c.offRouteM} m", "Distância à linha para avisar", null) {
                    WearSettings.update { it.copy(offRouteM = WearSettings.next(WearSettings.offRouteOptions, it.offRouteM)) }
                }
            }
            item {
                WideButton(
                    "Enviar voltas: " + if (c.autoSendToPhone) "Sim" else "Não",
                    "Ao parar, manda para o telemóvel", null,
                ) { WearSettings.update { it.copy(autoSendToPhone = !it.autoSendToPhone) } }
            }
        }
    }

    private fun gpsHint(sec: Int) = when {
        sec <= 1 -> "Mais preciso, gasta mais"
        sec <= 3 -> "Bicicleta / corrida"
        sec <= 5 -> "A pé (recomendado)"
        sec <= 10 -> "A pé, poupa bateria"
        else -> "Máxima poupança"
    }

    // ---------- Peças ----------

    @Composable
    private fun WideButton(label: String, secondary: String?, color: Color?, onClick: () -> Unit) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            colors = if (color != null) ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
            else ButtonDefaults.filledTonalButtonColors(),
            secondaryLabel = secondary?.let { s -> { Text(s, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
            label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        )
    }

    private fun sendToPhone(t: TrackSummary) {
        lifecycleScope.launch {
            runCatching { WearSync.send(this@MainActivity, WearSync.PATH_TRACK, t.name, store.loadRaw(t.id), imported = !TrackStore.hasGpsAltitude(t.id)) }
                .onSuccess { n -> toast(if (n > 0) "Enviado" else "Telemóvel longe: segue quando ligar") }
                .onFailure { toast("Erro: ${it.message}") }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun hasLocation() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
}
