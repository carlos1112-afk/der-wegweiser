package de.wegweiser.server.routing

import de.wegweiser.core.data.RoutingEnginePort
import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.routing.RouteCache
import de.wegweiser.core.routing.RoutePlanRequestV1

/**
 * Fan-out: prefer Valhalla, then BRouter. Cache only validated successes.
 * Never synthesizes geometry when all engines fail.
 */
class RoutingService(
    private val engines: List<Pair<String, RoutingEnginePort>>,
    private val cache: RouteCache = RouteCache(),
) {
    suspend fun plan(request: RoutePlanRequestV1): RoutingEngineResult {
        val key = RouteCache.keyFor(request)
        cache.get(key)?.let {
            return RoutingEngineResult.Success(listOf(it))
        }
        if (engines.isEmpty()) {
            return RoutingEngineResult.Failure(
                "no_engines",
                "No routing engines configured (VALHALLA_URL / BROUTER_URL)",
            )
        }
        val failures = mutableListOf<String>()
        for ((name, engine) in engines) {
            when (val result = engine.plan(request)) {
                is RoutingEngineResult.Success -> {
                    result.routes.firstOrNull()?.let { cache.put(key, it) }
                    return result
                }
                is RoutingEngineResult.Failure -> {
                    failures += "$name:${result.code}:${result.message}"
                }
            }
        }
        return RoutingEngineResult.Failure(
            code = "all_engines_failed",
            message = failures.joinToString(" | ").ifBlank { "no engine succeeded" },
        )
    }

    fun cacheSize(): Int = cache.size()
}
