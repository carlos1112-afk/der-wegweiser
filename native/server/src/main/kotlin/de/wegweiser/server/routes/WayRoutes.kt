package de.wegweiser.server.routes

import de.wegweiser.server.search.WayPointV1
import der.wegweiser.georouter.contracts.Coordinate
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class NearestWayBody(val lat: Double, val lon: Double)

@Serializable
data class NearestWayResponse(val ok: Boolean, val way: WayPointV1? = null, val errorCode: String? = null)

/**
 * Wo eine Route am eigenen Standort beginnen oder enden kann. Der Standort kommt im Body statt in der Adresse,
 * denn die Adresse landet im Log. [nearest] = null, wenn es gerade keine Auskunft über die Wege gibt.
 */
fun Route.wayRoutes(nearest: suspend (Coordinate) -> WayPointV1?) {
    post("/v1/ways/nearest") {
        val point = try {
            Json.decodeFromString(NearestWayBody.serializer(), call.receiveText()).let { Coordinate(it.lat, it.lon) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@post call.respond(HttpStatusCode.BadRequest, NearestWayResponse(ok = false, errorCode = "bad_request"))
        }
        val way = nearest(point)
        if (way == null) call.respond(HttpStatusCode.ServiceUnavailable, NearestWayResponse(ok = false, errorCode = "ways_unavailable"))
        else call.respond(NearestWayResponse(ok = true, way = way))
    }
}
