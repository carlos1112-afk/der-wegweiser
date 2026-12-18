package de.wegweiser.core.routing

import de.wegweiser.core.geo.GeoMath
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue
import kotlinx.serialization.Serializable

/**
 * On-device progress along the *original* validated route.
 * Free rejoin detection does not call KI and does not mint a new route by air-line.
 */
object NavigationTracker {
    /** Default off-route threshold (m). Configurable by caller. */
    const val DEFAULT_OFF_ROUTE_METERS = 40.0

    fun update(
        session: NavigationSessionV1,
        fix: GeoPoint,
        nowEpochMs: Long,
        offRouteThresholdMeters: Double = DEFAULT_OFF_ROUTE_METERS,
    ): NavigationUpdate {
        val path = session.originalRoute.candidate.geometry
        val proj = GeoMath.projectOntoPath(fix, path)
            ?: return NavigationUpdate(
                session = session.copy(lastFix = fix, lastFixEpochMs = nowEpochMs),
                offRoute = true,
                needsFreeRejoin = true,
                reason = "path_too_short",
            )

        val remaining = (proj.totalPathMeters - proj.alongMeters).coerceAtLeast(0.0)
        val off = proj.crossTrackMeters > offRouteThresholdMeters
        val updated = session.copy(
            lastFix = fix,
            lastFixEpochMs = nowEpochMs,
            remainingDistanceMeters = MetricValue.estimated(
                remaining,
                "m",
                "navigation-tracker",
            ),
        )
        return NavigationUpdate(
            session = updated,
            offRoute = off,
            needsFreeRejoin = off,
            reason = if (off) "cross_track_exceeded" else "on_route",
            alongMeters = proj.alongMeters,
            crossTrackMeters = proj.crossTrackMeters,
        )
    }
}

@Serializable
data class NavigationUpdate(
    val session: NavigationSessionV1,
    val offRoute: Boolean,
    /** Caller may request free rejoin route from server — never invent geometry here. */
    val needsFreeRejoin: Boolean,
    val reason: String,
    val alongMeters: Double? = null,
    val crossTrackMeters: Double? = null,
)
