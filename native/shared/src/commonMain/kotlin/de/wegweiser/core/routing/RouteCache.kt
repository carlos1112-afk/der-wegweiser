package de.wegweiser.core.routing

/**
 * In-memory corridor/route cache for funkloch. No fake routes — only stores validated ones.
 * A8: Eintraege laufen nach [ttlMillis] ab, damit keine veraltete Route ewig geliefert wird.
 */
class RouteCache(
    private val maxEntries: Int = 32,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(val route: ValidatedRouteV1, val storedAt: Long)
    private val byRequest = linkedMapOf<String, Entry>()

    fun put(requestKey: String, route: ValidatedRouteV1) {
        if (byRequest.containsKey(requestKey)) {
            byRequest.remove(requestKey)
        }
        byRequest[requestKey] = Entry(route, now())
        while (byRequest.size > maxEntries) {
            val first = byRequest.keys.first()
            byRequest.remove(first)
        }
    }

    fun get(requestKey: String): ValidatedRouteV1? {
        val e = byRequest[requestKey] ?: return null
        if (now() - e.storedAt > ttlMillis) {
            byRequest.remove(requestKey)
            return null
        }
        return e.route
    }

    fun clear() = byRequest.clear()

    fun size(): Int = byRequest.size

    companion object {
        /** 30 Minuten — Routing-Cache soll nicht ewig veraltete Routen liefern. */
        const val DEFAULT_TTL_MILLIS = 1_800_000L

        fun keyFor(request: RoutePlanRequestV1): String =
            listOf(
                request.origin.lat,
                request.origin.lon,
                request.destination.lat,
                request.destination.lon,
                request.profileId,
                request.preferTurnByTurn,
                request.via.joinToString(";") { "${it.lat},${it.lon}" },
            ).joinToString("|")
    }
}
