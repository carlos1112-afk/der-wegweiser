package der.wegweiser.georouter.navigation

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.RejoinCandidate
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingLimits
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.geometry.Distance.betweenM
import der.wegweiser.georouter.planning.RoutePlanner

/** Nächstes ansagbares Manöver mit Distanz zur Ansageposition. */
data class Announcement(val maneuver: ManeuverV1, val distanceToM: Double)

/** Ermittelt das nächste Manöver anhand des Fortschritts; Umschweife bleiben beim Original. */
class ManeuverAnnouncer(private val route: ValidatedRouteV1) {
    fun next(progressM: Double): Announcement? {
        val m = route.maneuvers.firstOrNull { it.distanceAlongM > progressM } ?: return null
        return Announcement(m, m.distanceAlongM - progressM)
    }
}

/**
 * Rückführung zur Originalroute. Immer 0 Token, keine KI.
 * Auswahl: kleinste Verbinderdistanz, dann frühester Eintritt.
 * Zusammenführung: Connector-Ende muss am Eintrittspunkt innerhalb Snap-Distanz liegen.
 */
class RejoinEngine(
    private val planners: List<RoutePlanner>,
    private val nowMs: () -> Long
) {
    /** Fortschritt des nächsten unerledigten Pflichtstopps entlang der Originalroute; null wenn keiner mehr folgt. */
    fun nextMandatoryStopM(
        route: ValidatedRouteV1,
        request: RouteRequestV1,
        progressM: Double,
        reachedIndices: Set<Int>
    ): Double? {
        val lengths = Distance.cumulative(route.geometry)
        for ((i, stop) in request.mandatoryStops.withIndex()) {
            if (i in reachedIndices) continue
            var stopProgress: Double? = null
            for (s in 0 until route.geometry.size - 1) {
                val proj = der.wegweiser.georouter.geometry.Projection.projectSegment(
                    stop, route.geometry[s], route.geometry[s + 1], lengths[s], s
                )
                if (proj.distanceM <= RoutingLimits.SNAP_M && proj.progressM >= progressM &&
                    (stopProgress == null || proj.progressM < stopProgress)
                ) stopProgress = proj.progressM
            }
            // Ein bereits passierter oder nicht auf der Route liegender Stopp darf den
            // nächsten Pflichtstopp nicht verdecken.
            if (stopProgress != null) return stopProgress
        }
        return null
    }

    /**
     * Berechnet Verbindungen zu allen Kandidaten und wählt den besten aus.
     * Liefert null, wenn kein Kandidat erreichbar ist (UI muss die Einschränkung anzeigen).
     */
    suspend fun computeConnector(
        currentPosition: RouteLocation,
        candidates: List<RejoinCandidate>,
        originalRequest: RouteRequestV1
    ): Pair<RejoinCandidate, ValidatedRouteV1>? {
        if (candidates.isEmpty()) return null
        val results = ArrayList<Pair<RejoinCandidate, ValidatedRouteV1>>(candidates.size)
        for (candidate in candidates) {
            val request = buildRejoinRequest(currentPosition, candidate, originalRequest)
            var connector: ValidatedRouteV1? = null
            for (planner in planners) {
                if (!planner.isAvailable()) continue
                connector = planner.plan(request).getOrNull()
                if (connector != null) break
            }
            if (connector != null) results.add(candidate to connector)
        }
        if (results.isEmpty()) return null
        return results.minWithOrNull(
            compareBy<Pair<RejoinCandidate, ValidatedRouteV1>> { (_, c) -> c.metrics.distanceM.value ?: Double.MAX_VALUE }
                .thenBy { (candidate, _) -> candidate.progressM }
        )
    }

    /**
     * Vereint Connector und Original-Rest ab dem Eintrittspunkt zu einer neuen Geometrie.
     * Der_original_Auftrag bleibt unverändert; das Ergebnis ist ein eigener Navigationsabschnitt.
     */
    fun mergeGeometry(
        connector: ValidatedRouteV1,
        original: ValidatedRouteV1,
        rejoinProgressM: Double
    ): Result<List<Coordinate>> {
        if (!rejoinProgressM.isFinite() || rejoinProgressM < 0.0) {
            return Result.failure(RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "rejoin progress invalid"))
        }
        val lengths = Distance.cumulative(original.geometry)
        val totalM = lengths.last()
        if (rejoinProgressM > totalM) {
            return Result.failure(RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "rejoin progress beyond route end"))
        }
        // Eintrittspunkt exakt an der Fortschrittsposition interpolieren (nicht naechster Vertex);
        // Rejoin-Kandidaten liegen regulaer mitten in einem Segment.
        val segmentIndex = when {
            rejoinProgressM >= totalM -> original.geometry.size - 2
            else -> lengths.indexOfFirst { it > rejoinProgressM }.let { if (it <= 0) 0 else it - 1 }
        }.coerceIn(0, original.geometry.size - 2)
        val segStart = lengths[segmentIndex]
        val segEnd = lengths[segmentIndex + 1]
        val segLen = segEnd - segStart
        val t = if (segLen <= 0.0) 0.0 else ((rejoinProgressM - segStart) / segLen).coerceIn(0.0, 1.0)
        val a = original.geometry[segmentIndex]
        val b = original.geometry[segmentIndex + 1]
        val entryPoint = Coordinate(
            lat = a.lat + (b.lat - a.lat) * t,
            lng = a.lng + (b.lng - a.lng) * t
        )
        val gap = betweenM(connector.geometry.last(), entryPoint)
        if (gap > RoutingLimits.SNAP_M) {
            return Result.failure(
                RoutingError(RoutingErrorCode.ENDPOINT_MISMATCH, "connector ends ${gap}m from rejoin point")
            )
        }
        val merged = ArrayList<Coordinate>(connector.geometry.size + original.geometry.size)
        merged.addAll(connector.geometry.dropLast(1))
        merged.add(entryPoint)
        // Rest der Originalroute hinter dem Eintrittspunkt (Teilstueck-Ende nicht doppeln).
        val startRemainder = when {
            t >= 1.0 -> segmentIndex + 2
            else -> segmentIndex + 1
        }
        for (i in startRemainder until original.geometry.size) {
            if (merged.last() != original.geometry[i]) merged.add(original.geometry[i])
        }
        return Result.success(merged)
    }

    private fun buildRejoinRequest(
        from: RouteLocation,
        to: RejoinCandidate,
        original: RouteRequestV1
    ): RouteRequestV1.Destination {
        val start = RouteLocation(
            lat = from.lat,
            lng = from.lng,
            source = LocationSource.GPS,
            observedAt = from.observedAt,
            accuracyM = from.accuracyM ?: 10.0,
            confirmed = true
        )
        // requestId muss in 1..128 Zeichen bleiben, auch wenn die Original-ID 128 Zeichen hat.
        val suffix = "_${nowMs()}_${to.progressM.toLong()}"
        val maxBaseLength = 128 - "rejoin_".length - suffix.length
        val requestId = "rejoin_" + original.requestId.take(maxBaseLength.coerceAtLeast(1)) + suffix
        return RouteRequestV1.Destination(
            version = 1,
            requestId = requestId,
            planning = PlanningMode.STANDARD,
            start = start,
            destination = to.position,
            mandatoryStops = emptyList(),
            interests = emptyList(),
            criteria = original.criteria,
            profile = original.profile
        )
    }
}
