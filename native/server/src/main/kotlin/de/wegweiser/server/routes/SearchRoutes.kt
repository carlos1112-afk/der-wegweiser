package de.wegweiser.server.routes

import de.wegweiser.server.search.PlaceSearchFailure
import de.wegweiser.server.search.PlaceSearchResult
import de.wegweiser.server.search.PlaceSearchService
import de.wegweiser.server.search.PlaceV1
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

/** [places] fehlt nur bei Fehlern: Standardwerte lässt das JSON weg, eine leere Liste muss aber ankommen. */
@Serializable
data class PlaceSearchResponse(val ok: Boolean, val places: List<PlaceV1>? = null, val errorCode: String? = null)

/** WP-1.1: Orte per Name oder Adresse. Kein Treffer ist eine gültige, leere Antwort. */
fun Route.searchRoutes(search: PlaceSearchService) {
    get("/v1/places/search") {
        when (val result = search.search(call.request.queryParameters["q"].orEmpty())) {
            is PlaceSearchResult.Found -> call.respond(PlaceSearchResponse(ok = true, places = result.places))
            is PlaceSearchResult.Failed -> call.respond(result.reason.status(), PlaceSearchResponse(ok = false, errorCode = result.reason.code))
        }
    }
}

private fun PlaceSearchFailure.status(): HttpStatusCode = when (this) {
    PlaceSearchFailure.INVALID_QUERY -> HttpStatusCode.BadRequest
    PlaceSearchFailure.RATE_LIMITED -> HttpStatusCode.TooManyRequests
    PlaceSearchFailure.NOT_CONFIGURED, PlaceSearchFailure.UNAVAILABLE -> HttpStatusCode.ServiceUnavailable
}
