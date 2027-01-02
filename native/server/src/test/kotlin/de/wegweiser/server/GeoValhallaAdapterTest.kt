package de.wegweiser.server

import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.server.routing.GeoRouterPlanning
import de.wegweiser.server.routing.GeoValhallaAdapter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue
import der.wegweiser.georouter.contracts.ManeuverAction
import kotlin.test.assertEquals

/** A3.1: georouter-Valhalla-Adapter parst Fixture -> gehashte ValidatedRouteV1. */
class GeoValhallaAdapterTest {

    private fun encodeShape(points: List<GeoPoint>): String {
        var lastLat = 0
        var lastLon = 0
        val factor = 1e6
        val sb = StringBuilder()
        fun enc(v: Int) {
            var value = if (v < 0) (v shl 1).inv() else (v shl 1)
            while (value >= 0x20) { sb.append(((0x20 or (value and 0x1f)) + 63).toChar()); value = value shr 5 }
            sb.append((value + 63).toChar())
        }
        for (p in points) {
            val lat = kotlin.math.round(p.lat * factor).toInt()
            val lon = kotlin.math.round(p.lon * factor).toInt()
            enc(lat - lastLat); enc(lon - lastLon); lastLat = lat; lastLon = lon
        }
        return sb.toString()
    }

    private fun adapter(): GeoValhallaAdapter =
        GeoValhallaAdapter(HttpClient(MockEngine { respond("", HttpStatusCode.OK) }), "http://127.0.0.1:1")

    @Test
    fun parsesFixtureToHashedGeoRoute() = runBlocking {
        val a = GeoPoint(52.52, 13.40)
        val b = GeoPoint(52.53, 13.41)
        val c = GeoPoint(52.535, 13.42)
        val shape = encodeShape(listOf(a, b, c))
        val json = """
            {"trip":{"legs":[{"shape":"$shape","summary":{"time":600.0,"length":2.4},
            "maneuvers":[
              {"type":"start","instruction":"Los","begin_shape_index":0},
              {"type":"left","instruction":"Links","begin_shape_index":1},
              {"type":"destination","instruction":"Ziel","begin_shape_index":2}
            ]}]}}
        """.trimIndent()
        val request = GeoRouterPlanning.buildDestinationRequest(
            requestId = "geo-valhalla-1",
            originLat = a.lat, originLon = a.lon,
            destinationLat = c.lat, destinationLon = c.lon,
            nowEpochMs = 1_000L,
        )
        val result = adapter().parseAndValidate(request, json)
        val route = result.getOrThrow()
        assertTrue(route.requestHash.length == 64 && route.requestHash.all { it in '0'..'9' || it in 'a'..'f' }, route.requestHash)
        assertTrue(route.contentHash.length == 64)
        assertTrue(route.maneuvers.size == 3)
    }

    @Test
    fun asksForGermanInstructions() = runBlocking {
        var sent = ""
        val engine = MockEngine { request ->
            sent = (request.body as TextContent).text
            respond("", HttpStatusCode.OK)
        }
        GeoValhallaAdapter(HttpClient(engine), "http://127.0.0.1:1").plan(
            GeoRouterPlanning.buildDestinationRequest(
                requestId = "geo-valhalla-de", originLat = 52.52, originLon = 13.40,
                destinationLat = 52.53, destinationLon = 13.41, nowEpochMs = 1_000L,
            ),
        )
        assertTrue("\"language\":\"de-DE\"" in sent, sent)
    }

    @Test
    fun parsesNumericManeuverTypesToCorrectActions() = runBlocking {
        val pts = listOf(
            GeoPoint(52.52, 13.40), GeoPoint(52.525, 13.41), GeoPoint(52.53, 13.42),
            GeoPoint(52.535, 13.43), GeoPoint(52.54, 13.44), GeoPoint(52.545, 13.45),
        )
        val shape = encodeShape(pts)
        val json = """
            {"trip":{"legs":[{"shape":"$shape","summary":{"time":600.0,"length":2.4},
            "maneuvers":[
              {"type":9,"instruction":"Slight right","begin_shape_index":0},
              {"type":10,"instruction":"Right","begin_shape_index":1},
              {"type":15,"instruction":"Left","begin_shape_index":2},
              {"type":16,"instruction":"Slight left","begin_shape_index":3},
              {"type":26,"instruction":"Roundabout","begin_shape_index":4},
              {"type":5,"instruction":"Destination","begin_shape_index":5}
            ]}]}}
        """.trimIndent()
        val last = pts.last()
        val request = GeoRouterPlanning.buildDestinationRequest(
            requestId = "geo-valhalla-num",
            originLat = pts.first().lat, originLon = pts.first().lon,
            destinationLat = last.lat, destinationLon = last.lon,
            nowEpochMs = 1_000L,
        )
        val route = adapter().parseAndValidate(request, json).getOrThrow()
        assertEquals(6, route.maneuvers.size)
        assertEquals(
            listOf(
                ManeuverAction.SLIGHT_RIGHT,
                ManeuverAction.TURN_RIGHT,
                ManeuverAction.TURN_LEFT,
                ManeuverAction.SLIGHT_LEFT,
                ManeuverAction.ROUNDABOUT,
                ManeuverAction.ARRIVE,
            ),
            route.maneuvers.map { it.action },
        )
    }

    @Test
    fun rampsExitsAndForksKeepTheirSide() = runBlocking {
        val types = listOf(18, 19, 20, 21, 23, 24)
        val pts = (0..6).map { GeoPoint(52.52 + it * 0.005, 13.40) }
        val maneuvers = types.mapIndexed { i, type -> """{"type":$type,"instruction":"x","begin_shape_index":$i}""" }
        val json = """{"trip":{"legs":[{"shape":"${encodeShape(pts)}","summary":{"time":600.0},"maneuvers":[${maneuvers.joinToString(",")}]}]}}"""
        val request = GeoRouterPlanning.buildDestinationRequest(
            requestId = "geo-valhalla-ramps",
            originLat = pts.first().lat, originLon = pts.first().lon,
            destinationLat = pts.last().lat, destinationLon = pts.last().lon,
            nowEpochMs = 1_000L,
        )
        val right = ManeuverAction.SLIGHT_RIGHT
        val left = ManeuverAction.SLIGHT_LEFT
        assertEquals(listOf(right, left, right, left, right, left), adapter().parseAndValidate(request, json).getOrThrow().maneuvers.map { it.action })
    }
}
