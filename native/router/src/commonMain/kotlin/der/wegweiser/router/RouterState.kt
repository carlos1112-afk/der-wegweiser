package der.wegweiser.router

import kotlinx.serialization.Serializable

@Serializable
data class RouterState(
    val backStack: List<Route>,
    val current: Route,
    val pendingTransition: TransitionType? = null,
    val transitionDirection: TransitionDirection = TransitionDirection.FORWARD
) {
    companion object {
        fun initial(): RouterState = RouterState(
            backStack = emptyList(),
            current = Route.StartScreen
        )
    }
}

@Serializable
enum class TransitionType {
    PUSH,
    POP,
    REPLACE,
    REPLACE_STACK
}

@Serializable
enum class TransitionDirection {
    FORWARD,
    BACKWARD
}