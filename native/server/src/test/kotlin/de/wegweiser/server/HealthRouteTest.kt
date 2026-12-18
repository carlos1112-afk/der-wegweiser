package de.wegweiser.server

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HealthRouteTest {
    @Test
    fun healthOkWithoutDatabase() = testApplication {
        application { module() }
        val response = client.get("/health")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("\"status\": \"ok\"") || body.contains("\"status\":\"ok\""), body)
        // Health ist OK ohne DB (not_configured) und mit laufender DB (up). Default-Felder
        // wie routeValidationVersion werden bei encodeDefaults=false ggf. weggelassen.
        assertTrue(
            body.contains("not_configured") || body.contains("route-validation") || body.contains("\"up\""),
            body,
        )
    }

    @Test
    fun readyOk() = testApplication {
        application { module() }
        val response = client.get("/ready")
        assertEquals(HttpStatusCode.OK, response.status)
    }
}
