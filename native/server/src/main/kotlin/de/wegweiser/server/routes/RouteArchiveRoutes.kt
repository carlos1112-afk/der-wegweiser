package de.wegweiser.server.routes

import der.wegweiser.georouter.contracts.ValidatedRouteV1
import de.wegweiser.server.adapters.DevAuthPort
import de.wegweiser.server.adapters.PostgresRouteArchive
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
data class RecentRoutesResponse(
    val ok: Boolean,
    val routes: List<ValidatedRouteV1> = emptyList(),
    val errorCode: String? = null,
)

/** A3.5b: Read-only letzte validierte (georouter-)Routen. 503 ohne DB/Archiv, 403 ohne Identitaet. */
fun Route.routeArchiveRoutes(
    archive: PostgresRouteArchive?,
    identity: suspend (ApplicationCall) -> String? = { DevAuthPort().currentUserId() },
) {
    get("/v1/route/recent") {
        if (archive == null) {
            call.respond(HttpStatusCode.ServiceUnavailable, RecentRoutesResponse(ok = false, errorCode = "archive_not_configured"))
            return@get
        }
        val userId = identity(call)
        if (userId.isNullOrBlank()) {
            call.respond(HttpStatusCode.Forbidden, RecentRoutesResponse(ok = false, errorCode = "identity_required"))
            return@get
        }
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 10
        call.respond(HttpStatusCode.OK, RecentRoutesResponse(ok = true, routes = archive.listRecent(limit)))
    }
}