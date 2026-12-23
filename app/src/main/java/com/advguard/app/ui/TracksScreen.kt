package com.advguard.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.advguard.app.data.TrackStore
import com.advguard.app.data.TrackSummary
import com.advguard.app.tracking.formatDuration
import java.util.Locale

/** Lista dos percursos guardados no telemóvel (gravados ou importados). */
@Composable
fun TracksScreen(
    tracks: List<TrackSummary>,
    onOpen: (TrackSummary) -> Unit,
    onFollow: (TrackSummary) -> Unit,
    onAnalyse: (TrackSummary) -> Unit,
    onRename: (TrackSummary, String) -> Unit,
    onShare: (TrackSummary) -> Unit,
    onDelete: (TrackSummary) -> Unit,
    onImport: () -> Unit,
    onUpload: ((TrackSummary) -> Unit)? = null,
    onSendToWatch: ((TrackSummary) -> Unit)? = null,
) {
    var toDelete by remember { mutableStateOf<TrackSummary?>(null) }
    var toRename by remember { mutableStateOf<TrackSummary?>(null) }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Percursos", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Button(onClick = onImport) {
                Icon(Icons.Filled.Add, null)
                Spacer(Modifier.width(6.dp))
                Text("Importar GPX")
            }
        }

        if (tracks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Ainda não há percursos.\nGrava uma volta ou importa um GPX.",
                    color = Color.Gray, fontSize = 16.sp,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tracks, key = { it.id }) { t ->
                    TrackRow(
                        t,
                        onOpen = { onOpen(t) },
                        onFollow = { onFollow(t) },
                        onAnalyse = { onAnalyse(t) },
                        onRename = { toRename = t },
                        onShare = { onShare(t) },
                        onDelete = { toDelete = t },
                        onUpload = onUpload?.let { up -> { up(t) } },
                        onSendToWatch = onSendToWatch?.let { send -> { send(t) } },
                    )
                }
            }
        }
    }

    toDelete?.let { t ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Apagar percurso?") },
            text = { Text("\"${t.name}\" vai ser apagado do telemóvel.") },
            confirmButton = {
                TextButton(onClick = { onDelete(t); toDelete = null }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }

    toRename?.let { t ->
        NameDialog(
            title = "Nome da volta",
            initial = t.name,
            placeholder = "Ex.: Porto - Valongo",
            onSave = { onRename(t, it); toRename = null },
            onDismiss = { toRename = null },
        )
    }
}

@Composable
private fun TrackRow(
    t: TrackSummary,
    onOpen: () -> Unit,
    onFollow: () -> Unit,
    onAnalyse: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onUpload: (() -> Unit)?,
    onSendToWatch: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .background(Color(0xFF1C1C1E), RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                t.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val date = TrackStore.displayName(t.startTime)
            val detail = String.format(Locale.forLanguageTag("pt-PT"), "%.2f km · %s", t.distanceM / 1000, formatDuration(t.durationMs))
            Text(
                if (date == t.name) detail else "$date · $detail",
                color = Color.Gray, fontSize = 14.sp,
            )
        }
        IconButton(onClick = onAnalyse) {
            Icon(Icons.Filled.BarChart, contentDescription = "Analisar", tint = Color(0xFFFF8F00))
        }
        IconButton(onClick = onFollow) {
            Icon(Icons.Filled.Navigation, contentDescription = "Seguir", tint = Color(0xFF2979FF))
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Mais", tint = Color.White)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Mudar nome") },
                    leadingIcon = { Icon(Icons.Filled.Edit, null) },
                    onClick = { menu = false; onRename() },
                )
                DropdownMenuItem(
                    text = { Text("Exportar GPX") },
                    leadingIcon = { Icon(Icons.Filled.Share, null) },
                    onClick = { menu = false; onShare() },
                )
                if (onUpload != null) DropdownMenuItem(
                    text = { Text("Enviar para a nuvem") },
                    leadingIcon = { Icon(Icons.Filled.CloudUpload, null) },
                    onClick = { menu = false; onUpload() },
                )
                if (onSendToWatch != null) DropdownMenuItem(
                    text = { Text("Enviar para o relógio") },
                    leadingIcon = { Icon(Icons.Filled.Watch, null) },
                    onClick = { menu = false; onSendToWatch() },
                )
                DropdownMenuItem(
                    text = { Text("Apagar") },
                    leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Color(0xFFEF5350)) },
                    onClick = { menu = false; onDelete() },
                )
            }
        }
    }
}
