package com.advguard.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.advguard.app.data.TrackSummary
import com.advguard.app.tracking.formatDuration
import java.util.Locale

/** Lista dos percursos gravados no telemóvel. */
@Composable
fun TracksScreen(
    tracks: List<TrackSummary>,
    onOpen: (TrackSummary) -> Unit,
    onShare: (TrackSummary) -> Unit,
    onDelete: (TrackSummary) -> Unit,
) {
    var toDelete by remember { mutableStateOf<TrackSummary?>(null) }

    if (tracks.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("Ainda não há percursos gravados.", color = Color.Gray, fontSize = 16.sp)
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize().background(Color.Black),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(tracks, key = { it.id }) { t ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color(0xFF1C1C1E), RoundedCornerShape(12.dp))
                        .clickable { onOpen(t) }
                        .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            String.format(Locale.forLanguageTag("pt-PT"), "%.2f km · %s", t.distanceM / 1000, formatDuration(t.durationMs)),
                            color = Color.Gray, fontSize = 14.sp,
                        )
                    }
                    IconButton(onClick = { onShare(t) }) {
                        Icon(Icons.Filled.Share, contentDescription = "Exportar GPX", tint = Color.White)
                    }
                    IconButton(onClick = { toDelete = t }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Apagar", tint = Color(0xFFEF5350))
                    }
                }
            }
        }
    }

    toDelete?.let { t ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Apagar percurso?") },
            text = { Text("O percurso de ${t.name} vai ser apagado do telemóvel.") },
            confirmButton = {
                TextButton(onClick = { onDelete(t); toDelete = null }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }
}
