package com.advguard.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.advguard.app.data.RideAnalysis
import com.advguard.app.data.TrackStore
import com.advguard.app.data.TrackSummary
import com.advguard.app.safety.SafetySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Loaded(val ride: RideAnalysis?)

/** Análise de uma volta: mapa e gráficos ligados entre si (o dedo num gráfico mostra o sítio no mapa). */
@Composable
fun AnalysisScreen(track: TrackSummary, store: TrackStore, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    // As voltas grandes têm milhares de pontos: lê e faz as contas fora da thread do ecrã.
    val loaded by produceState<Loaded?>(null, track.id) {
        value = withContext(Dispatchers.Default) { Loaded(RideAnalysis.of(store.load(track.id))) }
    }
    var style by rememberSaveable { mutableStateOf(MapStyle.STREETS) }

    val ready = loaded
    if (ready?.ride != null) {
        AnalysisContent(
            name = track.name,
            ride = ready.ride,
            crashImpactG = SafetySettings.config.value.sensitivity.impactG,
            onBack = onBack,
            onChangeMap = { style = style.next() },
        ) { marker, impacts, visible, modifier ->
            TrackMap(
                style = style,
                recording = visible,
                viewed = ready.ride.points,
                impacts = impacts,
                marker = marker,
                follow = false,
                followZoom = 15.0,
                hasLocationPermission = false,
                onFollowChanged = {},
                modifier = modifier,
            )
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (ready == null) CircularProgressIndicator()
        else Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Este percurso não tem horas gravadas, por isso não dá para fazer gráficos.", color = Color.Gray, fontSize = 16.sp)
            TextButton(onClick = onBack) { Text("Voltar") }
        }
    }
}
