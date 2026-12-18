package de.wegweiser.server

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import de.wegweiser.server.routing.GeoRouterPlanning
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** S1: georouter-native Request→Kandidat→Validierung erzeugt gehashte ValidatedRouteV1. */
class GeoRouterPlanningTest {
    @Test
    fun destinationRequestValidatesToHashedRoute() = runBlocking {
        val request = GeoRouterPlanning.buildDestinationRequest(
            requestId = "req-test-1",
            originLat = 52.52, originLon = 13.40,
            destinationLat = 52.53, destinationLon = 13.41,
            nowEpochMs = 1_000L,
        )
        val geometry = listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41))
        val totalM = der.wegweiser.georouter.geometry.Distance.cumulative(geometry).last()
        val candidate = GeoRouterPlanning.valhallaCandidate(
            requestId = "req-test-1",
            id = "valhalla-test-1",
            geometry = geometry,
            distanceMeters = totalM,
            durationSeconds = 300.0,
            maneuvers = listOf(
                ManeuverV1(geometryIndex = 0, distanceAlongM = 0.0, action = ManeuverAction.STRAIGHT, instruction = "Los geht's"),
                ManeuverV1(geometryIndex = 1, distanceAlongM = totalM, action = ManeuverAction.ARRIVE, instruction = "Ziel erreicht"),
            ),
            engineVersion = "valhalla-1.0",
            profile = "bicycle",
        )
        val route = GeoRouterPlanning.validate(request, candidate)
        assertEquals(64, route.requestHash.length)
        assertTrue(route.requestHash.all { it in '0'..'9' || it in 'a'..'f' }, route.requestHash)
        assertEquals(64, route.contentHash.length)
        assertEquals("valhalla-test-1", route.id)
        assertEquals(der.wegweiser.georouter.contracts.GuidanceCapability.TURN_BY_TURN, route.guidanceCapability)
    }
}
