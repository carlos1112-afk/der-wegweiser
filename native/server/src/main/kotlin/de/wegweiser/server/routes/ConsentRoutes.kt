package de.wegweiser.server.routes

import de.wegweiser.core.data.ConsentFeature
import de.wegweiser.server.adapters.ConsentStore
import de.wegweiser.server.adapters.DevAuthPort
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable

@Serializable
data class ConsentStateDto(val feature: String, val granted: Boolean)

@Serializable
data class ConsentListResponse(
    val ok: Boolean,
    val userId: String? = null,
    val consents: List<ConsentStateDto> = emptyList(),
    val errorCode: String? = null,
)

@Serializable
data class ConsentSetBody(val feature: String, val granted: Boolean)

@Serializable
data class ConsentSetResponse(
    val ok: Boolean,
    val feature: String? = null,
    val granted: Boolean? = null,
    val errorCode: String? = null,
)

/** A7: Opt-in lesen/setzen. Identitaet aus dem Request (A12-Seam). Fail-closed ohne Eintrag. */
fun Route.consentRoutes(
    store: ConsentStore,
    identity: suspend (ApplicationCall) -> String? = { DevAuthPort().currentUserId() },
) {
    get("/v1/consent") {
        val userId = identity(call)
        if (userId.isNullOrBlank()) {
            call.respond(HttpStatusCode.Forbidden, ConsentListResponse(ok = false, errorCode = "identity_required"))
            return@get
        }
        val consents = ConsentFeature.entries.map { ConsentStateDto(it.name, store.get(userId, it)) }
        call.respond(HttpStatusCode.OK, ConsentListResponse(ok = true, userId = userId, consents = consents))
    }
    put("/v1/consent") {
        val userId = identity(call)
        if (userId.isNullOrBlank()) {
            call.respond(HttpStatusCode.Forbidden, ConsentSetResponse(ok = false, errorCode = "identity_required"))
            return@put
        }
        val body = runCatching { call.receive<ConsentSetBody>() }.getOrElse {
            call.respond(HttpStatusCode.BadRequest, ConsentSetResponse(ok = false, errorCode = "bad_request"))
            return@put
        }
        val feature = ConsentFeature.entries.firstOrNull { it.name == body.feature }
        if (feature == null) {
            call.respond(HttpStatusCode.BadRequest, ConsentSetResponse(ok = false, errorCode = "unknown_feature"))
            return@put
        }
        store.set(userId, feature, body.granted)
        call.respond(HttpStatusCode.OK, ConsentSetResponse(ok = true, feature = feature.name, granted = body.granted))
    }
}
