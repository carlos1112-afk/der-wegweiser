package der.wegweiser.router

import kotlinx.coroutines.flow.StateFlow

actual class Router actual constructor() {
    private val core = RouterCore()

    actual val state: StateFlow<RouterState> get() = core.state

    actual fun push(route: Route) = core.push(route)

    actual fun pop(): Boolean = core.pop()

    actual fun popTo(routeType: String): Boolean = core.popTo(routeType)

    actual fun replace(route: Route) = core.replace(route)

    actual fun replaceStack(vararg routes: Route) = core.replaceStack(*routes)

    actual fun handleDeepLink(uri: String, source: DeepLinkSource): Boolean = core.handleDeepLink(uri, source)

    actual fun onBackPressed(): Boolean = core.onBackPressed()

    actual val canGoBack: Boolean get() = core.canGoBack

    actual fun onSaveInstanceState(): Map<String, Any> = core.onSaveInstanceState()

    actual fun onRestoreInstanceState(saved: Map<String, Any>) = core.onRestoreInstanceState(saved)
}
