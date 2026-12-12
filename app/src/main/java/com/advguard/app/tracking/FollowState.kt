package com.advguard.app.tracking

import com.advguard.app.data.TrackPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class FollowMode { FOLLOW, BACKTRACK }

/** O percurso que estou a seguir e como vou em relação a ele. */
data class FollowState(
    val name: String,
    val mode: FollowMode,
    val route: List<TrackPoint>,
    val progress: RouteProgress? = null,
    val offRoute: Boolean = false,
)

object FollowRepository {
    /** A partir de quantos metros da linha se considera fora do percurso. */
    const val OFF_ROUTE_M = 50.0

    private val _state = MutableStateFlow<FollowState?>(null)
    val state: StateFlow<FollowState?> = _state.asStateFlow()

    @Volatile
    var follower: RouteFollower? = null
        private set

    fun start(name: String, mode: FollowMode, route: List<TrackPoint>) {
        follower = RouteFollower(route)
        _state.value = FollowState(name, mode, route)
    }

    fun stop() {
        follower = null
        _state.value = null
    }

    internal fun update(block: (FollowState) -> FollowState) = _state.update { it?.let(block) }
}
