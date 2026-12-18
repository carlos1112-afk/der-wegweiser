package de.wegweiser.server

import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.routing.PolylineCodec
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.server.routing.BRouterAdapter
import de.wegweiser.server.routing.ValhallaAdapter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class ValhallaAdapterTest {

    private val origin = GeoPoint(52.52, 13.40)
    private val dest = GeoPoint(52.53, 13.41)

    /** Minimal polyline encoder (precision 6) for Valhalla-like shapes. */
    private fun encodeShape(points: List<GeoPoint>): String {
        var lastLat = 0
        var lastLon = 0
        val factor = 1e6
        val sb = StringBuilder()
        fun encodeSigned(v: Int) {
            var value = if (v < 0) (v shl 1).inv() else (v shl 1)
            while (value >= 0x20) {
                sb.append(((0x20 or (value and 0x1f)) + 63).toChar())
                value = value shr 5
            }
            sb.append((value + 63).toChar())
        }
        for (p in points) {
            val lat = kotlin.math.round(p.lat * factor).toInt()
            val lon = kotlin.math.round(p.lon * factor).toInt()
            encodeSigned(lat - lastLat)
            encodeSigned(lon - lastLon)
            lastLat = lat
            lastLon = lon
        }
        return sb.toString()
    }
    @Test
    fun parsesValidValhallaJson() {
        runBlocking {
        val shape = encodeShape(listOf(origin, dest, GeoPoint(52.535, 13.42)))
        assertTrue(PolylineCodec.decode(shape, 6).size >= 2)
        val json = """
            {
              "trip": {
                "legs": [{
                  "shape": "$shape",
                  "summary": {"time": 600.0, "length": 1.2},
                  "maneuvers": [
                    {"instruction": "Start", "begin_shape_index": 0, "length": 0.5},
                    {"instruction": "Ziel", "begin_shape_index": 2, "length": 0.0}
                  ]
                }]
              }
            }
        """.trimIndent()
        val client = HttpClient(MockEngine) {
            engine {
                addHandler {
                    respond(json, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
        }
        val adapter = ValhallaAdapter(client, baseUrl = "http://valhalla.test")
        val result = adapter.plan(
            RoutePlanRequestV1(origin, dest, profileId = "bicycle", preferTurnByTurn = true),
        )
        val ok = assertIs<RoutingEngineResult.Success>(result)
        assertTrue(ok.routes.isNotEmpty())
        assertTrue(ok.routes.first().candidate.geometry.size >= 2)
        assertTrue(ok.routes.first().candidate.maneuvers.isNotEmpty())
    }
    }

    @Test
    fun failsClosedWhenNotConfigured() {
        runBlocking {
        val adapter = ValhallaAdapter(HttpClient(MockEngine { respond("") }), baseUrl = null)
        val result = adapter.plan(RoutePlanRequestV1(origin, dest, profileId = "bicycle"))
        val fail = assertIs<RoutingEngineResult.Failure>(result)
        assertTrue(fail.code.contains("not_configured"))
    }
    }

    @Test
    fun failsOnEmptyGeometryNoAirline() {
        runBlocking {
        val client = HttpClient(MockEngine) {
            engine {
                addHandler {
                    respond(
                        """{"trip":{"legs":[{"shape":"","summary":{},"maneuvers":[]}]}}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
        }
        val adapter = ValhallaAdapter(client, "http://v")
        val result = adapter.plan(RoutePlanRequestV1(origin, dest, profileId = "bicycle"))
        assertIs<RoutingEngineResult.Failure>(result)
    }
    }

    @Test
    fun brouterParsesGeoJsonCoordinates() {
        runBlocking {
        val geo = """
            {"type":"FeatureCollection","features":[{
              "type":"Feature",
              "geometry":{"type":"LineString","coordinates":[[13.40,52.52],[13.41,52.53],[13.42,52.54]]}
            }]}
        """.trimIndent()
        val client = HttpClient(MockEngine) {
            engine { addHandler { respond(geo, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) } }
        }
        val adapter = BRouterAdapter(client, "http://brouter.test/brouter")
        val result = adapter.plan(RoutePlanRequestV1(origin, dest, profileId = "bicycle", preferTurnByTurn = false))
        assertIs<RoutingEngineResult.Success>(result)
    }
    }

    @Test
    fun rejectsMissingManeuverIndex() {
        runBlocking {
        val shape = encodeShape(listOf(origin, dest))
        val body = """{"trip":{"legs":[{"shape":"$shape","summary":{"time":60},"maneuvers":[{"instruction":"Go"}]}]}}"""
        val client = HttpClient(MockEngine { respond(body, HttpStatusCode.OK) })
        val result = ValhallaAdapter(client, "http://v").plan(RoutePlanRequestV1(origin, dest, profileId = "bicycle"))
        assertIs<RoutingEngineResult.Failure>(result)
    }
    }

    @Test
    fun brouterDoesNotClaimGuidanceForTrack() {
        runBlocking {
        val geo = """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"LineString","coordinates":[[13.40,52.52],[13.41,52.53]]}}]}"""
        val client = HttpClient(MockEngine { respond(geo, HttpStatusCode.OK) })
        val result = BRouterAdapter(client, "http://b").plan(RoutePlanRequestV1(origin, dest, profileId = "bicycle", preferTurnByTurn = true))
        assertIs<RoutingEngineResult.Failure>(result)
    }
    }

    @Test
    fun unsupportedProfileDoesNotCallRouter() {
        runBlocking {
        val client = HttpClient(MockEngine { error("Router must not be called") })
        val request = RoutePlanRequestV1(origin, dest, profileId = "unknown")
        assertIs<RoutingEngineResult.Failure>(ValhallaAdapter(client, "http://v").plan(request))
        assertIs<RoutingEngineResult.Failure>(BRouterAdapter(client, "http://b").plan(request))
    }

}
    }

