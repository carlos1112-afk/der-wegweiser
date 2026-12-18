package de.wegweiser.server

import de.wegweiser.core.data.ConsentFeature
import de.wegweiser.server.adapters.ConsentGate
import de.wegweiser.server.adapters.InMemoryConsentStore
import de.wegweiser.server.adapters.UserConsentAdapter
import de.wegweiser.server.routes.consentRoutes
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A7: Fail-closed Opt-in. Ohne Opt-in kein Sync; mit Opt-in Sync; Widerruf stoppt. */
class ConsentRouteTest {
    private fun setBody(feature: String, granted: Boolean) =
        """{"feature":"$feature","granted":$granted}"""

    @Test
    fun optInGateFlow() = testApplication {
        val store = InMemoryConsentStore()
        application {
            install(ContentNegotiation) { json() }
            routing { consentRoutes(store, identity = { it.request.headers["X-Dev-User"] }) }
        }
        val consent = UserConsentAdapter("alice", store)

        // Default: kein Opt-in -> Gate blockt.
        assertNull(runBlocking { ConsentGate.runIfOptedIn(consent, ConsentFeature.communitySync) { "synced" } })
        val get0 = client.get("/v1/consent") { header("X-Dev-User", "alice") }
        assertEquals(HttpStatusCode.OK, get0.status)
        assertTrue(get0.bodyAsText().replace(" ", "").contains("\"communitySync\",\"granted\":false"), get0.bodyAsText())

        // Opt-in setzen -> Gate erlaubt.
        val put = client.put("/v1/consent") {
            header("X-Dev-User", "alice"); contentType(ContentType.Application.Json); setBody(setBody("communitySync", true))
        }
        assertEquals(HttpStatusCode.OK, put.status)
        assertEquals("synced", runBlocking { ConsentGate.runIfOptedIn(consent, ConsentFeature.communitySync) { "synced" } })

        // Widerruf -> Gate blockt wieder.
        val revoke = client.put("/v1/consent") {
            header("X-Dev-User", "alice"); contentType(ContentType.Application.Json); setBody(setBody("communitySync", false))
        }
        assertEquals(HttpStatusCode.OK, revoke.status)
        assertNull(runBlocking { ConsentGate.runIfOptedIn(consent, ConsentFeature.communitySync) { "synced" } })
    }

    @Test
    fun unknownFeatureIs400() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing { consentRoutes(InMemoryConsentStore(), identity = { it.request.headers["X-Dev-User"] }) }
        }
        val resp = client.put("/v1/consent") {
            header("X-Dev-User", "alice"); contentType(ContentType.Application.Json); setBody(setBody("nope", true))
        }
        assertEquals(HttpStatusCode.BadRequest, resp.status)
        assertTrue(resp.bodyAsText().contains("unknown_feature"), resp.bodyAsText())
    }

    @Test
    fun missingIdentityIs403() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing { consentRoutes(InMemoryConsentStore(), identity = { it.request.headers["X-Dev-User"] }) }
        }
        val resp = client.get("/v1/consent")
        assertEquals(HttpStatusCode.Forbidden, resp.status)
        assertTrue(resp.bodyAsText().contains("identity_required"), resp.bodyAsText())
    }
}