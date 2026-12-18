package de.wegweiser.core.validation

import de.wegweiser.core.geo.MetricQuality
import de.wegweiser.core.routing.GuidanceCapability
import de.wegweiser.core.routing.RouteCandidateV1
import de.wegweiser.core.routing.ValidatedRouteV1

sealed class ValidationOutcome {
    data class Ok(val route: ValidatedRouteV1) : ValidationOutcome()
    data class Rejected(val reasons: List<String>) : ValidationOutcome()
}

/**
 * Deterministic route gate. Air-line fakes and track-only candidates cannot become
 * turn-by-turn navigation sessions.
 */
object RouteValidation {
    const val VERSION = "route-validation-v1"

    fun validate(
        candidate: RouteCandidateV1,
        requestId: String,
        contentHash: String,
        nowEpochMs: Long,
        requireTurnByTurn: Boolean = false,
    ): ValidationOutcome {
        val reasons = mutableListOf<String>()

        if (candidate.geometry.size < 2) {
            reasons += "geometry_too_short"
        }
        if (candidate.id.isBlank()) {
            reasons += "missing_id"
        }
        if (candidate.engineId.isBlank() || candidate.engineVersion.isBlank()) {
            reasons += "missing_engine_provenance"
        }
        if (candidate.metrics.distanceMeters.quality == MetricQuality.unknown) {
            reasons += "distance_unknown"
        }
        // Forbidden silent energy defaults: energy may be unknown, but never a fake "known" without source
        val energy = candidate.metrics.energyWh
        if (energy.quality == MetricQuality.known && energy.source.isNullOrBlank()) {
            reasons += "energy_known_without_source"
        }
        if (energy.quality != MetricQuality.unknown && energy.value != null && energy.value < 0.0) {
            reasons += "energy_negative"
        }

        if (requireTurnByTurn) {
            if (candidate.guidanceCapability != GuidanceCapability.turn_by_turn) {
                reasons += "not_turn_by_turn"
            }
            if (candidate.maneuvers.isEmpty()) {
                reasons += "missing_maneuvers"
            }
        }

        // Geometry must not collapse to a single point pair with zero length when distance claims known
        if (candidate.metrics.distanceMeters.quality == MetricQuality.known) {
            val d = candidate.metrics.distanceMeters.value
            if (d == null || d <= 0.0) {
                reasons += "distance_non_positive"
            }
        }

        if (reasons.isNotEmpty()) {
            return ValidationOutcome.Rejected(reasons)
        }

        return ValidationOutcome.Ok(
            ValidatedRouteV1(
                candidate = candidate,
                requestId = requestId,
                contentHash = contentHash,
                validationVersion = VERSION,
                validatedAtEpochMs = nowEpochMs,
            ),
        )
    }
}
