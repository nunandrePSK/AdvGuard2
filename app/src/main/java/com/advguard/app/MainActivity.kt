package com.advguard.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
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

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { hasLocation = hasLocationPermission() }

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
            tracks = store.list()
        }
        LaunchedEffect(tab) { if (tab == 1) tracks = store.list() }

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
            }
            val m = Modifier.weight(1f).fillMaxHeight()
            when (tab) {
                0 -> androidx.compose.foundation.layout.Box(m) {
                    RideScreen(
                        state = state,
                        viewed = viewed?.second.orEmpty(),
                        viewedName = viewed?.first,
                        hasLocationPermission = hasLocation,
                        onStart = {
                            if (hasLocationPermission()) TrackingService.start(this@MainActivity)
                            else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                        },
                        onStop = { TrackingService.stop(this@MainActivity) },
                        onClearViewed = { viewed = null },
                        menuVisible = menuVisible,
                        onToggleMenu = { menuVisible = !menuVisible },
                    )
                }
                else -> androidx.compose.foundation.layout.Box(m) {
                    TracksScreen(
                        tracks = tracks,
                        onOpen = { t -> viewed = t.name to store.load(t.id); tab = 0 },
                        onShare = { t -> shareGpx(t) },
                        onDelete = { t -> store.delete(t.id); tracks = store.list() },
                    )
                }
            }
          }
        }
    }

    private fun shareGpx(t: TrackSummary) {
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "AdvGuard_${t.id}.gpx")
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
