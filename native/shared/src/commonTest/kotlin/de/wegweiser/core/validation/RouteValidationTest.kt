package de.wegweiser.core.validation

import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue
import de.wegweiser.core.routing.GuidanceCapability
import de.wegweiser.core.routing.Maneuver
import de.wegweiser.core.routing.RouteCandidateV1
import de.wegweiser.core.routing.RouteKind
import de.wegweiser.core.routing.RouteMetrics
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RouteValidationTest {

    private fun metrics(
        distance: MetricValue = MetricValue.known(1200.0, "m", "valhalla"),
        energy: MetricValue = MetricValue.unknown("Wh"),
    ) = RouteMetrics(
        distanceMeters = distance,
        durationSeconds = MetricValue.estimated(400.0, "s", "valhalla"),
        elevationGainMeters = MetricValue.unknown("m"),
        elevationLossMeters = MetricValue.unknown("m"),
        energyWh = energy,
        headwindFactor = MetricValue.unknown("ratio"),
    )

    private fun candidate(
        maneuvers: List<Maneuver> = listOf(
            Maneuver(0, "geradeaus", GeoPoint(52.52, 13.40)),
        ),
        capability: GuidanceCapability = GuidanceCapability.turn_by_turn,
        energy: MetricValue = MetricValue.unknown("Wh"),
        distance: MetricValue = MetricValue.known(1200.0, "m", "valhalla"),
        geometry: List<GeoPoint> = listOf(GeoPoint(52.52, 13.40), GeoPoint(52.53, 13.41)),
    ) = RouteCandidateV1(
        id = "c1",
        geometry = geometry,
        maneuvers = maneuvers,
        metrics = metrics(distance = distance, energy = energy),
        engineId = "valhalla",
        engineVersion = "3.x",
        profileId = "bicycle",
        guidanceCapability = capability,
        kind = RouteKind.free,
    )

    @Test
    fun acceptsTurnByTurnWithUnknownEnergy() {
        val result = RouteValidation.validate(
            candidate = candidate(),
            requestId = "req-1",
            contentHash = "hash",
            nowEpochMs = 1L,
            requireTurnByTurn = true,
        )
        assertIs<ValidationOutcome.Ok>(result)
    }

    @Test
    fun rejectsTrackWhenTurnByTurnRequired() {
        val result = RouteValidation.validate(
            candidate = candidate(capability = GuidanceCapability.track, maneuvers = emptyList()),
            requestId = "req-1",
            contentHash = "hash",
            nowEpochMs = 1L,
            requireTurnByTurn = true,
        )
        val rejected = assertIs<ValidationOutcome.Rejected>(result)
        assertTrue(rejected.reasons.contains("not_turn_by_turn"))
        assertTrue(rejected.reasons.contains("missing_maneuvers"))
    }

    @Test
    fun rejectsKnownEnergyWithoutSource_noFake80Wh() {
        // Explicitly forbid "known" energy without provenance (the old remainingWh || 80 smell)
        val fake = MetricValue.known(80.0, "Wh", source = "")
        // source blank — construct via copy path: known() requires source string but empty should fail validation
        val energy = MetricValue(value = 80.0, unit = "Wh", quality = de.wegweiser.core.geo.MetricQuality.known, source = null)
        val result = RouteValidation.validate(
            candidate = candidate(energy = energy),
            requestId = "req-1",
            contentHash = "hash",
            nowEpochMs = 1L,
            requireTurnByTurn = true,
        )
        val rejected = assertIs<ValidationOutcome.Rejected>(result)
        assertTrue(rejected.reasons.contains("energy_known_without_source"), rejected.reasons.toString())
        // silence unused
        @Suppress("UNUSED_VARIABLE")
        val _f = fake
    }

    @Test
    fun rejectsEmptyGeometry() {
        val result = RouteValidation.validate(
            candidate = candidate(geometry = emptyList()),
            requestId = "req-1",
            contentHash = "hash",
            nowEpochMs = 1L,
        )
        val rejected = assertIs<ValidationOutcome.Rejected>(result)
        assertTrue(rejected.reasons.contains("geometry_too_short"))
    }
}
