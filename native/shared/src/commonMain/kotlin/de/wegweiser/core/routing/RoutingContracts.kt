package de.wegweiser.core.routing

import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue
import kotlinx.serialization.Serializable

@Serializable
enum class GuidanceCapability {
    track,
    turn_by_turn,
}

@Serializable
enum class RouteKind {
    free,
    premium,
    offline_cache,
    gpx_import,
    recorded_ride,
}

@Serializable
data class Maneuver(
    val index: Int,
    val instruction: String,
    val point: GeoPoint,
    val distanceMetersToNext: Double? = null,
)

@Serializable
data class RouteMetrics(
    val distanceMeters: MetricValue,
    val durationSeconds: MetricValue,
    val elevationGainMeters: MetricValue,
    val elevationLossMeters: MetricValue,
    val energyWh: MetricValue,
    val headwindFactor: MetricValue,
)

@Serializable
data class RouteCandidateV1(
    val id: String,
    val geometry: List<GeoPoint>,
    val maneuvers: List<Maneuver>,
    val metrics: RouteMetrics,
    val engineId: String,
    val engineVersion: String,
    val profileId: String,
    val guidanceCapability: GuidanceCapability,
    val kind: RouteKind,
)

/**
 * Only a validated route may start guided navigation.
 * Track-only geometry stays display-only ([GuidanceCapability.track]).
 */
@Serializable
data class ValidatedRouteV1(
    val candidate: RouteCandidateV1,
    val requestId: String,
    val contentHash: String,
    val validationVersion: String,
    val validatedAtEpochMs: Long,
)

@Serializable
data class NavigationSessionV1(
    val sessionId: String,
    val originalRoute: ValidatedRouteV1,
    val activeReroute: ValidatedRouteV1? = null,
    val remainingDistanceMeters: MetricValue,
    val lastFix: GeoPoint? = null,
    val lastFixEpochMs: Long? = null,
)

/** Planning request — no silent coordinate invention. */
@Serializable
data class RoutePlanRequestV1(
    val origin: GeoPoint,
    val destination: GeoPoint,
    val via: List<GeoPoint> = emptyList(),
    val profileId: String,
    val preferTurnByTurn: Boolean = true,
)
