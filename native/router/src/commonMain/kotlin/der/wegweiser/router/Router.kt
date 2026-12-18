package der.wegweiser.router

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

expect class Router() {
    val state: StateFlow<RouterState>

    fun push(route: Route)
    fun pop(): Boolean
    fun popTo(routeType: String): Boolean
    fun replace(route: Route)
    fun replaceStack(vararg routes: Route)
    fun handleDeepLink(uri: String, source: DeepLinkSource): Boolean
    fun onBackPressed(): Boolean
    val canGoBack: Boolean
    fun onSaveInstanceState(): Map<String, Any>
    fun onRestoreInstanceState(saved: Map<String, Any>)
}

/**
 * Gemeinsame, plattformunabhaengige Zustandsmaschine. Android- und iOS-actual delegieren
 * hierher, damit Back-Sperren, Deep Links und Persistenz auf beiden Zielen identisch sind.
 */
internal class RouterCore {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }
    private val _state = MutableStateFlow(RouterState.initial())
    val state: StateFlow<RouterState> = _state.asStateFlow()

    fun push(route: Route) {
        _state.update { current ->
            current.copy(
                backStack = current.backStack + current.current,
                current = route,
                pendingTransition = TransitionType.PUSH,
                transitionDirection = TransitionDirection.FORWARD
            )
        }
    }

    fun pop(): Boolean {
        var popped = false
        _state.update { current ->
            if (current.backStack.isEmpty()) {
                popped = false
                current
            } else {
                popped = true
                current.copy(
                    backStack = current.backStack.dropLast(1),
                    current = current.backStack.last(),
                    pendingTransition = TransitionType.POP,
                    transitionDirection = TransitionDirection.BACKWARD
                )
            }
        }
        return popped
    }

    fun popTo(routeType: String): Boolean {
        var found = false
        _state.update { current ->
            when {
                current.current.typeName() == routeType -> {
                    found = true
                    current
                }
                else -> {
                    val index = current.backStack.indexOfLast { it.typeName() == routeType }
                    if (index < 0) {
                        found = false
                        current
                    } else {
                        found = true
                        current.copy(
                            backStack = current.backStack.take(index),
                            current = current.backStack[index],
                            pendingTransition = TransitionType.POP,
                            transitionDirection = TransitionDirection.BACKWARD
                        )
                    }
                }
            }
        }
        return found
    }

    fun replace(route: Route) {
        _state.update { current ->
            current.copy(
                current = route,
                pendingTransition = TransitionType.REPLACE,
                transitionDirection = TransitionDirection.FORWARD
            )
        }
    }

    fun replaceStack(vararg routes: Route) {
        if (routes.isEmpty()) return
        _state.update {
            RouterState(
                backStack = routes.dropLast(1).toList(),
                current = routes.last(),
                pendingTransition = TransitionType.REPLACE_STACK,
                transitionDirection = TransitionDirection.FORWARD
            )
        }
    }

    fun handleDeepLink(uri: String, source: DeepLinkSource): Boolean {
        @Suppress("UNUSED_VARIABLE")
        val handledSource = source
        val parsed = DeepLinkParser.parse(uri) ?: return false
        if (parsed.isEmpty()) return false
        replaceStack(*parsed.toTypedArray())
        return true
    }

    /** true = Back wurde konsumiert; false = System/App darf schliessen. */
    fun onBackPressed(): Boolean {
        val current = _state.value.current
        return when (current) {
            // Waehrend aktiver Navigation nicht per Back verlassen.
            is Route.ActiveNavigation -> false
            // Pflicht-Consent ist ein Safety-Gate und darf nicht weggedrueckt werden.
            is Route.ConsentModal -> if (current.required) false else pop()
            else -> pop()
        }
    }

    val canGoBack: Boolean
        get() = _state.value.backStack.isNotEmpty()

    fun onSaveInstanceState(): Map<String, Any> {
        val current = _state.value
        val encoded = json.encodeToString(RouterState.serializer(), current)
        return mapOf(
            "routerState" to encoded,
            "backStackSize" to current.backStack.size
        )
    }

    fun onRestoreInstanceState(saved: Map<String, Any>) {
        val encoded = saved["routerState"] as? String ?: return
        try {
            val restored = json.decodeFromString(RouterState.serializer(), encoded)
            _state.update { restored }
        } catch (_: Exception) {
            // Restore failed, keep current state
        }
    }
}
