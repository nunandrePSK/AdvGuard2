package com.advguard.app.tracking

import com.advguard.app.data.TrackPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** O estado da gravação em curso, partilhado entre o serviço e o ecrã. */
data class TrackingState(
    val recording: Boolean = false,
    val trackId: String? = null,
    val startTime: Long = 0L,
    val points: List<TrackPoint> = emptyList(),
    val distanceM: Double = 0.0,
    val speedKmh: Float = 0f,
    val altitudeM: Double? = null,
    val accuracyM: Float? = null,
    val crashDetection: Boolean = false,
)

/**
 * Um "quadro" único onde o serviço escreve e o ecrã lê.
 * O StateFlow avisa o ecrã sempre que algo muda.
 */
object TrackingRepository {
    private val _state = MutableStateFlow(TrackingState())
    val state: StateFlow<TrackingState> = _state.asStateFlow()

    internal fun update(block: (TrackingState) -> TrackingState) = _state.update(block)
}
