package de.wegweiser.server

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import de.wegweiser.server.routes.searchRoutes
import de.wegweiser.server.search.NearestWays
import de.wegweiser.server.search.PlaceSearchFailure
import de.wegweiser.server.search.PlaceSearchResult
import de.wegweiser.server.search.PlaceSearchService
import de.wegweiser.server.search.PlaceV1
import de.wegweiser.server.search.normalizeQuery
import de.wegweiser.server.search.parseNearestWays
import de.wegweiser.server.search.parsePlaces
import der.wegweiser.georouter.contracts.Coordinate
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaceSearchTest {
    private val asked = mutableListOf<HttpRequestData>()
    private val askedAtMs = mutableListOf<Long>()

    private fun service(
        body: String = "[]", status: HttpStatusCode = HttpStatusCode.OK, url: String? = "http://geo/", intervalMs: Long = 0,
        waitMs: Long = 0, timeoutMs: Long = 8_000, clock: () -> Long = { System.nanoTime() / 1_000_000 },
        ways: suspend (List<Coordinate>) -> List<Coordinate?>? = { p -> p.map { null } },
    ) = PlaceSearchService(
        HttpClient(MockEngine { asked += it; askedAtMs += System.nanoTime() / 1_000_000; delay(waitMs); respond(body, status) }), url,
        minIntervalMs = intervalMs, timeoutMs = timeoutMs, nearestWays = ways, nowMs = clock,
    )

    private fun place(name: String, address: String, lat: String = "52.5", lon: String = "13.4") =
        """{"name":"$name","lat":"$lat","lon":"$lon","display_name":"Anzeige, Rest","address":{$address}}"""

    private fun one(entry: String): PlaceV1 = parsePlaces("[$entry]")!!.single()

    @Test
    fun addressComesBeforeShopsInTheSameHouse() {
        val house = """"road":"Torstraße","house_number":"1","suburb":"Mitte","postcode":"10119","city":"Berlin","country_code":"de""""
        val found = parsePlaces("[${place("Soho House", house)},${place("", house)}]")!!
        assertEquals(listOf("Torstraße 1", "Soho House"), found.map { it.name })
        assertEquals(listOf("10119 Berlin, Mitte", "Torstraße 1, 10119 Berlin"), found.map { it.detail })
    }

    @Test
    fun detailTellsPlacesWithTheSameNameApart() {
        val german = """"country":"Deutschland","country_code":"de""""
        assertEquals("Brandenburg", one(place("Potsdam", """"city":"Potsdam","state":"Brandenburg",$german""")).detail)
        assertEquals("10827 Berlin, Schöneberg", one(place("Hauptstraße", """"road":"Hauptstraße","suburb":"Schöneberg","postcode":"10827","city":"Berlin",$german""")).detail)
        assertEquals("1010 Wien, Österreich", one(place("Stephansplatz", """"postcode":"1010","city":"Wien","country":"Österreich","country_code":"at"""")).detail)
        assertEquals("Anzeige", one(place("", german)).name)
        assertEquals("Hooge 5" to "25859 Hooge", one(place("", """"house_number":"5","postcode":"25859","village":"Hooge",$german""")).let { it.name to it.detail })
    }

    @Test
    fun samePlaceIsListedOnce() {
        val address = """"city":"Berlin","country_code":"de""""
        val near = place("Platz", address)
        assertEquals(1, parsePlaces("[$near,${place("Platz", address, lat = "52.501")}]")!!.size)
        assertEquals(2, parsePlaces("[$near,${place("Platz", address, lat = "52.6")}]")!!.size)
    }

    @Test
    fun brokenAnswerIsNeverReportedAsNoMatch() {
        listOf("", "{}", "null", "<html>", "[1]", "[{}]", "[${place("A", "", lat = "91")}]", "[${place("A", "", lat = "NaN")}]").forEach { assertNull(parsePlaces(it), it) }
        assertEquals(emptyList(), parsePlaces("[]"))
        assertEquals(listOf("B"), parsePlaces("[{\"name\":5},${place("B", "")}]")!!.map { it.name })
    }

    @Test
    fun queryIsTrimmedAndLimited() {
        assertEquals("Torstraße 1, Berlin", normalizeQuery("  Torstraße \n 1,  Berlin "))
        assertEquals(120, normalizeQuery("a".repeat(120))?.length)
        listOf("", "  ", "a", "..", "a".repeat(121), "ab\u0000c").forEach { assertNull(normalizeQuery(it), it) }
    }

    @Test
    fun asksGeocoderWithPolicyParameters() = runBlocking {
        service().search("Café & Bar?")
        val request = asked.single()
        assertEquals("/search", request.url.encodedPath)
        assertEquals("Café & Bar?", request.url.parameters["q"])
        assertEquals(listOf("jsonv2", "5", "de", "de"), listOf("format", "limit", "countrycodes", "accept-language").map { request.url.parameters[it] })
        assertEquals("wegweiser-server", request.headers[HttpHeaders.UserAgent])
    }

    @Test
    fun failuresKeepTheirReason() = runBlocking {
        fun reason(s: PlaceSearchService, q: String = "Berlin") = runBlocking { (s.search(q) as PlaceSearchResult.Failed).reason }
        assertEquals(PlaceSearchFailure.NOT_CONFIGURED, reason(service(url = null)))
        assertEquals(PlaceSearchFailure.NOT_CONFIGURED, reason(service(url = " ")))
        assertEquals(PlaceSearchFailure.INVALID_QUERY, reason(service(), "a"))
        assertTrue(asked.isEmpty())
        assertEquals(PlaceSearchFailure.UNAVAILABLE, reason(service(status = HttpStatusCode.InternalServerError)))
        assertEquals(PlaceSearchFailure.UNAVAILABLE, reason(service(body = "<html>")))
        assertEquals(PlaceSearchFailure.UNAVAILABLE, reason(service(waitMs = 5_000, timeoutMs = 50)))
        val offline = PlaceSearchService(HttpClient(MockEngine { throw IOException("weg") }), "http://geo")
        assertEquals(PlaceSearchFailure.UNAVAILABLE, reason(offline))
    }

    @Test
    fun sameSearchIsAnsweredFromCacheUntilItExpires() = runBlocking {
        var now = 0L
        val service = service("[${place("A", "")}]", clock = { now })
        val first = service.search("Berlin")
        assertEquals(first, service.search(" berlin "))
        assertEquals(1, asked.size)
        now += 60 * 60 * 1_000L
        service.search("Berlin")
        assertEquals(2, asked.size)
    }

    @Test
    fun failuresAreNotCached() = runBlocking {
        val service = service(status = HttpStatusCode.BadGateway)
        repeat(2) { service.search("Berlin") }
        assertEquals(2, asked.size)
    }

    @Test
    fun crowdIsSlowedDownThenTurnedAway() = runBlocking {
        // Stehende Uhr: Alle Anfragen kommen im selben Augenblick.
        val service = service(intervalMs = 1_500, clock = { 0L })
        val results = (1..4).map { async { service.search("Ort $it") } }.awaitAll()
        assertEquals(3, results.count { it is PlaceSearchResult.Found })
        assertEquals(1, results.count { it == PlaceSearchResult.Failed(PlaceSearchFailure.RATE_LIMITED) })
    }

    @Test
    fun requestsToTheGeocoderKeepTheirDistance() = runBlocking {
        // Erst warmlaufen: Sonst kommt die erste Anfrage durch das Laden der Klassen verspätet an.
        service().search("warm")
        askedAtMs.clear()
        val service = service(intervalMs = 200)
        (1..3).map { async { service.search("Ort $it") } }.awaitAll()
        val gaps = askedAtMs.zipWithNext { a, b -> b - a }
        // Etwas Luft für ungenaue Uhren.
        assertTrue(gaps.size == 2 && gaps.all { it >= 120 }, "$gaps")
    }

    @Test
    fun sameSearchAtTheSameTimeAsksOnce() = runBlocking {
        val service = service("[${place("A", "")}]", intervalMs = 200)
        val results = (1..3).map { async { service.search("Potsdam") } }.awaitAll()
        assertEquals(1, asked.size)
        assertEquals(1, results.toSet().size)
    }

    @Test
    fun outageOfTheWaysIsNotRemembered() = runBlocking {
        var ways: List<Coordinate?>? = null
        val service = service("[${place("Park", "", lat = "52.6")}]", ways = { ways })
        assertEquals(listOf(52.6), (service.search("Park") as PlaceSearchResult.Found).places.map { it.lat })
        ways = listOf(Coordinate(52.609, 13.4))
        assertEquals(listOf(52.609), (service.search("Park") as PlaceSearchResult.Found).places.map { it.lat })
    }

    @Test
    fun placeFarFromEveryWayMovesToTheNearestOne() = runBlocking {
        val body = "[${place("Nah", "", lat = "52.5")},${place("Park", "", lat = "52.6")},${place("Meer", "", lat = "54.0")},${place("Ohne", "", lat = "55.0")}]"
        val service = service(body, ways = { points ->
            assertEquals(4, points.size)
            listOf(Coordinate(52.5002, 13.4), Coordinate(52.609, 13.4), Coordinate(54.5, 13.4), null)
        })
        val (near, park, sea, none) = (service.search("x1") as PlaceSearchResult.Found).places
        assertEquals(52.5 to null, near.lat to near.wayDistanceM)
        assertEquals(52.609, park.lat)
        assertTrue(park.wayDistanceM!! in 990..1010)
        assertEquals(54.0 to null, sea.lat to sea.wayDistanceM)
        assertEquals(55.0 to null, none.lat to none.wayDistanceM)
    }

    @Test
    fun nearestEdgeWinsAndMissingAnswerChangesNothing() = runBlocking {
        val points = listOf(Coordinate(52.5, 13.4), Coordinate(52.6, 13.4))
        val body = """[{"edges":[{"correlated_lat":52.51,"correlated_lon":13.4},{"correlated_lat":52.501,"correlated_lon":13.4},{}]},{"edges":null}]"""
        assertEquals(listOf(Coordinate(52.501, 13.4), null), parseNearestWays(points, body))
        assertNull(parseNearestWays(points, "[]"))
        listOf("[]" to HttpStatusCode.OK, "kaputt" to HttpStatusCode.OK, body to HttpStatusCode.BadRequest).forEach { (answer, status) ->
            assertNull(NearestWays(HttpClient(MockEngine { respond(answer, status) }), "http://v").find(points))
        }
    }

    @Test
    fun routeAnswersWithStatusAndNeverEchoesTheQuery() = testApplication {
        val service = service("[${place("Alexanderplatz", """"city":"Berlin","country_code":"de"""")}]")
        val broken = service(status = HttpStatusCode.InternalServerError)
        val nothing = service()
        application {
            install(ContentNegotiation) { json(serverJson) }
            routing { searchRoutes(service); route("/kaputt") { searchRoutes(broken) }; route("/leer") { searchRoutes(nothing) } }
        }
        val found = client.get("/v1/places/search?q=Alexanderplatz")
        assertEquals(HttpStatusCode.OK, found.status)
        val hit = Json.parseToJsonElement(found.bodyAsText()).jsonObject["places"]!!.jsonArray.single().jsonObject
        assertEquals(listOf("Alexanderplatz", "Berlin"), listOf("name", "detail").map { hit[it]!!.jsonPrimitive.content })
        // Die App unterscheidet „nichts gefunden“ am leeren Feld von einer unverständlichen Antwort.
        assertEquals("""{"ok":true,"places":[]}""", Json.parseToJsonElement(client.get("/leer/v1/places/search?q=xyz").bodyAsText()).toString())
        assertEquals(HttpStatusCode.BadRequest, client.get("/v1/places/search").status)
        val failed = client.get("/kaputt/v1/places/search?q=Geheimstra%C3%9Fe")
        assertEquals(HttpStatusCode.ServiceUnavailable, failed.status)
        assertTrue("search_unavailable" in failed.bodyAsText())
        assertFalse("Geheim" in failed.bodyAsText())
    }

    /** Mit dem echten Netty: Nur dort scheitert die kaputte Kodierung schon vor der Route. */
    @Test
    fun searchTextNeverReachesTheLog() {
        val log = ListAppender<ILoggingEvent>().apply { start() }
        val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as ch.qos.logback.classic.Logger
        root.addAppender(log)
        val server = embeddedServer(Netty, port = 0, host = "127.0.0.1", module = Application::module).start()
        try {
            val port = runBlocking { server.engine.resolvedConnectors().first().port }
            // Roh über den Socket: Ein HTTP-Client lehnte die kaputte Kodierung schon selbst ab.
            fun status(query: String, path: String = "/v1/places/search") = Socket("127.0.0.1", port).use {
                it.getOutputStream().write("GET $path?q=$query HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray())
                it.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
            }
            assertEquals(400, status("Geheimstrasse%2"))
            assertEquals(400, status("Geheimstrasse", path = "/v1/places/search%2"))
            assertEquals(503, status("Geheimstrasse%201"))
        } finally {
            server.stop(0, 0)
            root.detachAppender(log)
        }
        val lines = log.list.map { "${it.formattedMessage} ${it.throwableProxy?.message}" }
        assertTrue(lines.any { "/v1/places/search" in it }, "$lines")
        assertTrue(lines.none { "Geheim" in it }, "$lines")
    }

    @Test
    fun withoutConfigurationTheServerSaysSo() = testApplication {
        application { module() }
        val response = client.get("/v1/places/search?q=Berlin")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertTrue("search_not_configured" in response.bodyAsText())
    }
}
