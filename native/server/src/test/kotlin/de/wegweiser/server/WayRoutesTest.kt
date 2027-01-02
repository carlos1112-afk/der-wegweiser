package de.wegweiser.server

import de.wegweiser.server.routes.wayRoutes
import de.wegweiser.server.search.WayPointV1
import de.wegweiser.server.search.reachable
import der.wegweiser.georouter.contracts.Coordinate
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class WayRoutesTest {
    private val here = Coordinate(52.5, 13.4)

    private fun ApplicationTestBuilder.server(nearest: suspend (Coordinate) -> WayPointV1?) = application {
        install(ContentNegotiation) { json(serverJson) }
        routing { wayRoutes(nearest) }
    }

    private suspend fun ApplicationTestBuilder.ask(body: String) = client.post("/v1/ways/nearest") { setBody(body) }

    @Test
    fun onlyAPointFarFromTheWayIsMoved() {
        // 0,0003° Breite sind rund 33 m, 0,001° rund 111 m, 0,02° rund 2,2 km.
        assertEquals(WayPointV1(52.5, 13.4), reachable(here, Coordinate(52.5003, 13.4)))
        assertEquals(WayPointV1(52.501, 13.4, 111), reachable(here, Coordinate(52.501, 13.4)))
        assertEquals(WayPointV1(52.5, 13.4), reachable(here, Coordinate(52.52, 13.4)))
        assertEquals(WayPointV1(52.5, 13.4), reachable(here, null))
    }

    @Test
    fun answersWithTheWayAndItsDistance() = testApplication {
        var asked: Coordinate? = null
        server { asked = it; WayPointV1(52.501, 13.4, 111) }
        val answer = ask("""{"lat":52.5,"lon":13.4}""")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals(here, asked)
        assertEquals("""{"ok":true,"way":{"lat":52.501,"lon":13.4,"wayDistanceM":111}}""", Json.parseToJsonElement(answer.bodyAsText()).toString())
    }

    @Test
    fun outageAndNonsenseAreTold() = testApplication {
        server { null }
        val down = ask("""{"lat":52.5,"lon":13.4}""")
        assertEquals(HttpStatusCode.ServiceUnavailable, down.status)
        assertEquals(setOf("ok", "errorCode"), Json.parseToJsonElement(down.bodyAsText()).jsonObject.keys)
        listOf("", "[]", "{}", """{"lat":91,"lon":0}""", """{"lat":"x","lon":0}""").forEach {
            assertEquals(HttpStatusCode.BadRequest, ask(it).status, it)
        }
    }
}
