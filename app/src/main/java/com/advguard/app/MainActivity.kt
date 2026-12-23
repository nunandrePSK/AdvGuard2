package com.advguard.app

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.advguard.app.data.Gpx
import com.advguard.app.data.GpxReader
import com.advguard.app.tracking.FollowMode
import com.advguard.app.tracking.FollowRepository
import com.advguard.app.sync.WearSync
import com.advguard.app.ui.NameDialog
import com.advguard.app.ui.AccountScreen
import com.advguard.app.ui.AnalysisScreen
import com.advguard.app.cloud.Cloud
import com.advguard.app.cloud.Supabase
import androidx.compose.material.icons.filled.Person
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.advguard.app.ui.SafetyScreen
import com.advguard.app.ui.CrashOverlay
import com.advguard.app.safety.CrashState
import com.advguard.app.safety.Emergency
import androidx.compose.material.icons.filled.Shield
import com.advguard.app.data.TrackPoint
import com.advguard.app.data.TrackStore
import com.advguard.app.data.TrackSummary
import com.advguard.app.tracking.TrackingRepository
import com.advguard.app.tracking.TrackingService
import com.advguard.app.ui.RideScreen
import com.advguard.app.ui.TracksScreen
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var store: TrackStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = TrackStore(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFF8F00))) {
                App()
            }
        }
    }

    @Composable
    private fun App() {
        val state by TrackingRepository.state.collectAsStateWithLifecycle()
        var tab by rememberSaveable { mutableStateOf(0) }
        var menuVisible by rememberSaveable { mutableStateOf(true) }
        val showMenu = menuVisible || tab != 0
        var hasLocation by remember { mutableStateOf(hasLocationPermission()) }
        var tracks by remember { mutableStateOf(emptyList<TrackSummary>()) }
        var viewed by remember { mutableStateOf<Pair<String, List<TrackPoint>>?>(null) }
        // Volta aberta no ecrã de análise (por cima da lista de percursos).
        var analysing by rememberSaveable { mutableStateOf<String?>(null) }
        val following by FollowRepository.state.collectAsStateWithLifecycle()
        val cloudUser by Supabase.user.collectAsStateWithLifecycle()
        // Volta acabada de gravar, à espera de nome.
        var toName by remember { mutableStateOf<String?>(null) }
        var wasRecording by remember { mutableStateOf(state.recording) }
        LaunchedEffect(state.recording) {
            if (wasRecording && !state.recording && state.points.size >= 2) toName = state.trackId
            wasRecording = state.recording
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { hasLocation = hasLocationPermission() }

        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenMultipleDocuments()
        ) { uris ->
            val n = uris.count { importGpx(it) }
            tracks = store.list()
            val msg = when {
                uris.isEmpty() -> null
                n == 0 -> "Não encontrei pontos nesse ficheiro"
                n == 1 -> "1 percurso importado"
                else -> "$n percursos importados"
            }
            msg?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        }

        fun startRecording() {
            if (hasLocationPermission()) TrackingService.start(this@MainActivity)
            else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
        }


        LaunchedEffect(Unit) {
            val wanted = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }.filter { !granted(it) }
            if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
        }

        // Ecrã sempre ligado enquanto grava (útil no suporte do guiador).
        LaunchedEffect(state.recording) {
            if (state.recording) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // A gravar, o ecrã fica na posição em que está (deitar a mota não o faz rodar).
            requestedOrientation = if (state.recording) ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            tracks = store.list()
        }
        LaunchedEffect(tab) { if (tab == 1) tracks = store.list() }
        // Volta que chegou do relógio (ou outra mudança na lista): atualiza.
        val storeChanges by TrackStore.changes.collectAsStateWithLifecycle()
        LaunchedEffect(storeChanges) { tracks = store.list() }

        // Em paisagem, o menu passa para uma barra estreita à esquerda para não roubar altura.
        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

        Scaffold(
            containerColor = Color.Black,
            bottomBar = {
                if (!landscape && showMenu) NavigationBar(containerColor = Color(0xFF111111)) {
                    NavigationBarItem(
                        selected = tab == 0, onClick = { tab = 0 },
                        icon = { Icon(Icons.Filled.TwoWheeler, null) }, label = { Text("Andar") },
                    )
                    NavigationBarItem(
                        selected = tab == 1, onClick = { tab = 1 },
                        icon = { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text("Percursos") },
                    )
                    NavigationBarItem(
                        selected = tab == 2, onClick = { tab = 2 },
                        icon = { Icon(Icons.Filled.Shield, null) }, label = { Text("Segurança") },
                    )
                    NavigationBarItem(
                        selected = tab == 3, onClick = { tab = 3 },
                        icon = { Icon(Icons.Filled.Person, null) }, label = { Text("Conta") },
                    )
                }
            },
        ) { padding ->
          Row(Modifier.fillMaxSize().padding(padding)) {
            if (landscape && showMenu) NavigationRail(containerColor = Color(0xFF111111)) {
                NavigationRailItem(
                    selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.TwoWheeler, null) }, label = { Text("Andar") },
                )
                NavigationRailItem(
                    selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text("Percursos") },
                )
                NavigationRailItem(
                    selected = tab == 2, onClick = { tab = 2 },
                    icon = { Icon(Icons.Filled.Shield, null) }, label = { Text("Segurança") },
                )
                NavigationRailItem(
                    selected = tab == 3, onClick = { tab = 3 },
                    icon = { Icon(Icons.Filled.Person, null) }, label = { Text("Conta") },
                )
            }
            val m = Modifier.weight(1f).fillMaxHeight()
            when (tab) {
                0 -> androidx.compose.foundation.layout.Box(m) {
                    RideScreen(
                        state = state,
                        viewed = viewed?.second.orEmpty(),
                        viewedName = viewed?.first,
                        hasLocationPermission = hasLocation,
                        onStart = { startRecording() },
                        onStop = { TrackingService.stop(this@MainActivity) },
                        onClearViewed = { viewed = null },
                        menuVisible = menuVisible,
                        onToggleMenu = { menuVisible = !menuVisible },
                        following = following,
                        onBacktrack = {
                            viewed = null
                            FollowRepository.start("Voltar ao início", FollowMode.BACKTRACK, state.points.reversed())
                        },
                        // Deixar de seguir desliga o alarme mas deixa a linha no mapa.
                        onStopFollow = {
                            following?.let { f -> viewed = f.name to f.route }
                            FollowRepository.stop()
                        },
                        onClearMap = {
                            FollowRepository.stop()
                            viewed = null
                        },
                    )
                }
                2 -> androidx.compose.foundation.layout.Box(m) { SafetyScreen() }
                3 -> androidx.compose.foundation.layout.Box(m) { AccountScreen(store) }
                else -> androidx.compose.foundation.layout.Box(m) {
                    val open = analysing?.let { id -> tracks.firstOrNull { it.id == id } }
                    if (open != null) AnalysisScreen(open, store, onBack = { analysing = null })
                    else TracksScreen(
                        tracks = tracks,
                        onOpen = { t -> viewed = t.name to store.load(t.id); tab = 0 },
                        onFollow = { t ->
                            // Seguir um percurso liga também a gravação, que é o que mantém o GPS e o alarme ativos.
                            viewed = null
                            FollowRepository.start(t.name, FollowMode.FOLLOW, store.load(t.id))
                            if (!state.recording) startRecording()
                            tab = 0
                        },
                        onAnalyse = { t -> analysing = t.id },
                        onRename = { t, name -> store.rename(t.id, name); tracks = store.list() },
                        onShare = { t -> shareGpx(t) },
                        onUpload = if (cloudUser != null) { t -> uploadTrack(t.id) } else null,
                        onSendToWatch = { t -> sendToWatch(t) },
                        onDelete = { t -> store.delete(t.id); tracks = store.list() },
                        onImport = { importLauncher.launch(arrayOf("*/*")) },
                    )
                }
            }
          }
        }

        // Contagem de queda por cima de tudo, mesmo com o ecrã bloqueado.
        val crash by Emergency.state.collectAsStateWithLifecycle()
        LaunchedEffect(crash is CrashState.Countdown) {
            val on = crash is CrashState.Countdown
            setShowWhenLocked(on)
            setTurnScreenOn(on)
        }
        CrashOverlay(crash)

        toName?.let { id ->
            NameDialog(
                title = "Dar nome à volta",
                initial = "",
                placeholder = "Ex.: Porto - Valongo",
                onSave = { name -> store.rename(id, name); tracks = store.list(); toName = null; autoUpload(id) },
                onDismiss = { toName = null; autoUpload(id) },
            )
        }
    }

    /** Envia uma volta para a nuvem em segundo plano. */
    private fun uploadTrack(id: String, quiet: Boolean = false) {
        lifecycleScope.launch {
            val t = store.list().firstOrNull { it.id == id } ?: return@launch
            runCatching { Cloud.uploadTrack(t, store.load(id)) }
                .onSuccess { if (!quiet) Toast.makeText(this@MainActivity, "\"${t.name}\" enviada para a nuvem", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(this@MainActivity, "Não foi possível enviar: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    /** Manda um percurso para a app AdvGuard do relógio, pela ligação Bluetooth. */
    private fun sendToWatch(t: TrackSummary) {
        lifecycleScope.launch {
            runCatching { WearSync.send(this@MainActivity, WearSync.PATH_ROUTE, t.name, store.load(t.id)) }
                .onSuccess { n ->
                    val msg = if (n > 0) "\"${t.name}\" enviado para o relógio"
                    else "Nenhum relógio ligado agora. Segue quando o relógio ligar."
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                }
                .onFailure { Toast.makeText(this@MainActivity, "Não foi possível enviar para o relógio: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun autoUpload(id: String) {
        if (Cloud.ready && Cloud.settings.value.autoUpload) uploadTrack(id, quiet = true)
    }

    /** Lê um GPX escolhido pelo utilizador e guarda-o como percurso. Devolve true se correu bem. */
    private fun importGpx(uri: Uri): Boolean = runCatching {
        val gpx = contentResolver.openInputStream(uri)!!.use { GpxReader.read(it) }
        if (gpx.points.size < 2) return false
        val fileName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
        // A app antiga punha no GPX um nome automático ("AdvRide_..."); aí o nome do ficheiro é mais útil.
        val name = gpx.name?.takeUnless { it.startsWith("AdvRide_") || it.isBlank() }
            ?: fileName ?: "Percurso importado"
        store.import(name, gpx.points)
        true
    }.getOrDefault(false)

    private fun shareGpx(t: TrackSummary) {
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        val safeName = t.name.replace(Regex("[^\\p{L}\\p{N} _-]+"), "").trim().replace(' ', '_').ifEmpty { t.id }
        val file = File(dir, "$safeName.gpx")
        file.writeText(Gpx.write(t.name, store.load(t.id)))
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/gpx+xml")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Exportar GPX"))
    }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun hasLocationPermission() = granted(Manifest.permission.ACCESS_FINE_LOCATION)
}
