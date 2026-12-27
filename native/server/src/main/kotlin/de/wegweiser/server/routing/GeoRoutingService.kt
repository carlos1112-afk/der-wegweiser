package de.wegweiser.server.routing

import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1

/**
 * A3.3: Fan-out über georouter-Engines (z. B. Valhalla, dann BRouter). Fail-closed:
 * kein Engine -> no_engines; alle Fehler -> all_engines_failed. Keine Luftlinie.
 * Engines sind als suspend-Lambdas gehalten, damit Adapter ohne Interface-Zwang andocken.
 */
class GeoRoutingService(
    private val engines: List<Pair<String, suspend (RouteRequestV1) -> Result<ValidatedRouteV1>>>,
) {
    suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        if (engines.isEmpty()) {
            return Result.failure(IllegalStateException("no_engines"))
        }
        val failures = mutableListOf<String>()
        for ((name, engine) in engines) {
            val result = runCatching { engine(request) }.getOrElse { Result.failure(it) }
            if (result.isSuccess) return result
            failures += "$name: ${result.exceptionOrNull()?.message ?: "failed"}"
        }
        return Result.failure(IllegalStateException("all_engines_failed: ${failures.joinToString(" | ")}"))
    }
}