package de.wegweiser.server

import de.wegweiser.server.routing.GeoBRouterAdapter
import de.wegweiser.server.routing.GeoRouterPlanning
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** A3.2: georouter-BRouter-Adapter parst GeoJSON -> gehashte ValidatedRouteV1 (guidance TRACK). */
class GeoBRouterAdapterTest {

    private fun adapter(): GeoBRouterAdapter =
        GeoBRouterAdapter(HttpClient(MockEngine { respond("", HttpStatusCode.OK) }), "http://127.0.0.1:17777/brouter")

    @Test
    fun parsesGeoJsonToHashedTrackRoute() = runBlocking {
        val geoJson = """
            {"type":"FeatureCollection","features":[{ "geometry":{ "type":"LineString",
            "coordinates":[[13.40,52.52],[13.41,52.53],[13.42,52.535]] } }]}
        """.trimIndent()
        val request = GeoRouterPlanning.buildDestinationRequest(
            requestId = "geo-brouter-1",
            originLat = 52.52, originLon = 13.40,
            destinationLat = 52.535, destinationLon = 13.42,
            nowEpochMs = 1_000L,
        )
        val route = adapter().parseGeoJson(request, geoJson).getOrThrow()
        assertTrue(route.requestHash.length == 64 && route.requestHash.all { it in '0'..'9' || it in 'a'..'f' }, route.requestHash)
        assertTrue(route.contentHash.length == 64)
        assertTrue(route.maneuvers.isEmpty())
        assertTrue(route.geometry.size == 3)
    }
}