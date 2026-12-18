package com.advguard.wear

import com.advguard.app.data.TrackPoint
import com.advguard.app.tracking.RouteFollower
import com.advguard.app.tracking.RouteProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** O percurso que estou a seguir e como vou em relação a ele. */
data class FollowInfo(
    val name: String,
    val backtrack: Boolean,          // true = "voltar ao início" pelo caminho feito
    val route: List<TrackPoint>,
    val progress: RouteProgress? = null,
    val offRoute: Boolean = false,
)

/** Estado da gravação, partilhado entre o serviço (que escreve) e o ecrã (que lê). */
data class WatchState(
    val recording: Boolean = false,
    val trackId: String? = null,
    val startTime: Long = 0L,
    val points: List<TrackPoint> = emptyList(),
    val distanceM: Double = 0.0,
    val speedKmh: Float = 0f,
    val accuracyM: Float? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val bearing: Float? = null,
    val follow: FollowInfo? = null,
)

object WatchRepository {
    private val _state = MutableStateFlow(WatchState())
    val state: StateFlow<WatchState> = _state.asStateFlow()

    @Volatile
    var follower: RouteFollower? = null
        private set

    fun startFollow(name: String, route: List<TrackPoint>, backtrack: Boolean = false) {
        follower = RouteFollower(route)
        _state.update { it.copy(follow = FollowInfo(name, backtrack, route)) }
    }

    fun stopFollow() {
        follower = null
        _state.update { it.copy(follow = null) }
    }

    internal fun update(block: (WatchState) -> WatchState) = _state.update(block)
}
