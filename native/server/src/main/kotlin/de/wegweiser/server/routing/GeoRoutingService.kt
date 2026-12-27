package de.wegweiser.server.routing

import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1

/**
 * A3.3/A3.5: Fan-out über georouter-Engines (z. B. Valhalla, dann BRouter) mit TTL-Cache.
 * Fail-closed: kein Engine -> no_engines; alle Fehler -> all_engines_failed. Keine Luftlinie.
 * Der Cache hält nur bereits validierte Routen.
 */
class GeoRoutingService(
    private val engines: List<Pair<String, suspend (RouteRequestV1) -> Result<ValidatedRouteV1>>>,
    private val cache: GeoRouteCache = GeoRouteCache(),
) {
    suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        val key = GeoRouteCache.keyFor(request)
        cache.get(key)?.let { return Result.success(it) }
        if (engines.isEmpty()) {
            return Result.failure(IllegalStateException("no_engines"))
        }
        val failures = mutableListOf<String>()
        for ((name, engine) in engines) {
            val result = runCatching { engine(request) }.getOrElse { Result.failure(it) }
            if (result.isSuccess) {
                result.getOrNull()?.let { cache.put(key, it) }
                return result
            }
            failures += "$name: ${result.exceptionOrNull()?.message ?: "failed"}"
        }
        return Result.failure(IllegalStateException("all_engines_failed: ${failures.joinToString(" | ")}"))
    }

    fun cacheSize(): Int = cache.size()
}