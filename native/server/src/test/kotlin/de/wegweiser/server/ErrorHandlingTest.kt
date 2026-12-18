package de.wegweiser.server

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ErrorHandlingTest {
    // A10: Interne Details duerfen nie in der Client-Antwort landen.
    @Test
    fun internalDetailNotLeaked() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            installErrorHandling()
            routing { get("/boom") { error("secret-internal-detail-xyz") } }
        }
        val response = client.get("/boom")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        val body = response.bodyAsText()
        assertFalse(body.contains("secret-internal-detail-xyz"), body)
        assertTrue(body.contains("internal"), body)
    }
}
