package der.wegweiser.router

/**
 * Parst Custom-Scheme- und Universal-Links in einen kompletten Router-Stack.
 * Unterstuetzt `wegweiser://` (Spec) und das bisher verwendete `derwegweiser://`.
 * Kein java.net.URI: der Parser laeuft unveraendert auf Android und iOS.
 */
object DeepLinkParser {

    private const val UNIVERSAL_HOST = "der-wegweiser.app"

    fun parse(url: String): List<Route>? {
        val cleaned = url.trim().substringBefore('#').substringBefore('?')
        if (cleaned.isEmpty()) return null
        val schemeEnd = cleaned.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = cleaned.substring(0, schemeEnd).lowercase()
        val afterScheme = cleaned.substring(schemeEnd + 3)
        if (afterScheme.isEmpty()) return null

        if (scheme == "wegweiser" || scheme == "derwegweiser") {
            val segments = afterScheme.trimEnd('/').split('/').filter { it.isNotEmpty() }
            return parseCustom(segments)
        }
        if (scheme == "http" || scheme == "https") {
            val slash = afterScheme.indexOf('/')
            val host = (if (slash >= 0) afterScheme.substring(0, slash) else afterScheme)
                .substringBefore(':')
                .lowercase()
            val segments = (if (slash >= 0) afterScheme.substring(slash + 1) else "")
                .trimEnd('/')
                .split('/')
                .filter { it.isNotEmpty() }
            return if (host == UNIVERSAL_HOST) parseUniversal(segments) else listOf(Route.ExternalRoute(cleaned))
        }
        return null
    }

    private fun parseCustom(segments: List<String>): List<Route>? {
        val head = segments.firstOrNull() ?: return null
        val id = segments.getOrNull(1)?.takeIf { it.isNotBlank() && it.length <= 128 }
        return when (head) {
            "route" -> id?.let { listOf(Route.StartScreen, Route.MapView(RouteReference(it))) }
            "navigate" -> id?.let { listOf(Route.StartScreen, Route.ActiveNavigation(it)) }
            "planner" -> listOf(Route.StartScreen, Route.SimpleRoutePlanner())
            "archive" -> listOf(Route.StartScreen, Route.RouteArchive)
            "settings" -> listOf(Route.StartScreen, Route.Settings)
            "offline" -> listOf(Route.StartScreen, Route.OfflinePackageManager)
            "today" -> listOf(Route.StartScreen, Route.TodayTour())
            else -> null
        }
    }

    private fun parseUniversal(segments: List<String>): List<Route>? {
        val head = segments.firstOrNull() ?: return null
        val id = segments.getOrNull(1)?.takeIf { it.isNotBlank() && it.length <= 128 }
        return when (head) {
            "route" -> id?.let { listOf(Route.StartScreen, Route.MapView(RouteReference(it))) }
            "navigate" -> id?.let { listOf(Route.StartScreen, Route.ActiveNavigation(it)) }
            "invite" -> if (id != null) listOf(Route.StartScreen) else null
            else -> null
        }
    }
}
