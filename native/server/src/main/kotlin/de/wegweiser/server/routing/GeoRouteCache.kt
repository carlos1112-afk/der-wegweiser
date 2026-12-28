package de.wegweiser.server.routing

import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1

/**
 * A3.5: georouter-Route-Cache mit TTL. Speichert nur bereits validierte Routen; abgelaufene
 * Einträge werden verworfen (keine ewige veraltete Route). Schlüssel ist der vollständige
 * kanonische Request, damit ein Cache-Hit nie an eine andere requestId/Validierungsbasis gebunden ist.
 */
class GeoRouteCache(
    private val maxEntries: Int = 32,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(val route: ValidatedRouteV1, val storedAt: Long)
    private val byKey = linkedMapOf<String, Entry>()

    fun put(key: String, route: ValidatedRouteV1) {
        if (byKey.containsKey(key)) byKey.remove(key)
        byKey[key] = Entry(route, now())
        while (byKey.size > maxEntries) byKey.remove(byKey.keys.first())
    }

    fun get(key: String): ValidatedRouteV1? {
        val e = byKey[key] ?: return null
        if (now() - e.storedAt > ttlMillis) { byKey.remove(key); return null }
        return e.route
    }

    fun clear() = byKey.clear()
    fun size(): Int = byKey.size

    companion object {
        const val DEFAULT_TTL_MILLIS = 1_800_000L

        fun keyFor(request: RouteRequestV1): String =
            RoutingJson.encodeToString(RouteRequestV1.serializer(), request)
    }
}