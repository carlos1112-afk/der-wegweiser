package de.wegweiser.server

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import de.wegweiser.server.routing.GeoRouterPlanning
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** A3.5b (ohne DB): der vom Archiv genutzte Serialisierungspfad erhält Hashes/Inhalt. */
class GeoArchiveSerializationTest {
    @Test
    fun archiveJsonRoundTripKeepsHashesAndGeometry() = runBlocking {
        val req = GeoRouterPlanning.buildDestinationRequest("ser-1", 52.52, 13.40, 52.53, 13.41, 1_000L)
        val geom = listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41))
        val cand = GeoRouterPlanning.valhallaCandidate(
            requestId = "ser-1", id = "s", geometry = geom,
            distanceMeters = Distance.cumulative(geom).last(), durationSeconds = 90.0,
            maneuvers = emptyList(), engineVersion = "t", profile = "bicycle",
        )
        val route = GeoRouterPlanning.validate(req, cand)
        val json = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        val back = RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), json)
        assertEquals(route.contentHash, back.contentHash)
        assertEquals(route.requestHash, back.requestHash)
        assertEquals(route.geometry.size, back.geometry.size)
    }
}