package der.wegweiser.georouter.validation

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Parst eine untrusted JSON-Repräsentation in ein [RouteRequestV1].
 * Jeder Verstoß wird als [RoutingError] mit Code INVALID_REQUEST gemeldet, niemals als
 * rohe Deserialisierungs-Exception. Pflichtfelder werden vor dem Decode geprüft, damit
 * Kotlin-Defaults keine fehlenden TS-Pflichtfelder verdecken. Unbekannte Felder werden –
 * wie im TS-Parser `parseRouteRequest` – verworfen und gelangen nie in den Hash.
 */
fun parseRouteRequest(input: String): RouteRequestV1 {
    val element: JsonElement = try {
        RoutingJson.parseToJsonElement(input)
    } catch (e: Exception) {
        throw RoutingError(RoutingErrorCode.INVALID_REQUEST, "malformed JSON: ${e.message}")
    }
    return parseRouteRequest(element)
}

fun parseRouteRequest(element: JsonElement): RouteRequestV1 {
    val obj = element as? JsonObject
        ?: throw RoutingError(RoutingErrorCode.INVALID_REQUEST, "request must be an object")
    requireKeys(
        obj,
        listOf("kind", "version", "requestId", "planning", "start", "mandatoryStops", "interests", "criteria", "profile")
    )
    val kind = (obj["kind"] as? JsonPrimitive)
        ?.takeIf { it.isString }?.content
        ?: throw invalid("kind must be a string")
    when (kind) {
        "destination" -> {
            requireKeys(obj, listOf("destination"))
            if ("targetDistanceM" in obj) throw invalid("destination request must not carry targetDistanceM")
        }
        "roundtrip" -> {
            requireKeys(obj, listOf("targetDistanceM"))
            if ("destination" in obj) throw invalid("roundtrip request must not carry destination")
        }
        else -> throw invalid("unsupported kind '$kind'")
    }

    val start = obj["start"] as? JsonObject ?: throw invalid("start must be an object")
    requireKeys(start, listOf("lat", "lng", "source", "observedAt", "accuracyM", "confirmed"))
    val criteria = obj["criteria"] as? JsonObject ?: throw invalid("criteria must be an object")
    requireKeys(criteria, listOf("hard", "wishes", "weights"))
    val weights = criteria["weights"] as? JsonObject ?: throw invalid("criteria.weights must be an object")
    requireKeys(weights, listOf("asphalt", "nature", "flat"))
    val profile = obj["profile"] as? JsonObject ?: throw invalid("profile must be an object")
    requireKeys(
        profile,
        listOf("bike", "batteryPercent", "batteryCapacityWh", "confirmedAt", "consentVersion")
    )
    (obj["mandatoryStops"] as? JsonArray)?.forEach { stop ->
        val point = stop as? JsonObject ?: throw invalid("mandatoryStops entries must be objects")
        requireKeys(point, listOf("lat", "lng"))
    }

    val sanitized = sanitizeRequest(obj, kind)
    val request = try {
        RoutingJson.decodeFromJsonElement(RouteRequestV1.serializer(), sanitized)
    } catch (e: RoutingError) {
        throw e
    } catch (e: Exception) {
        throw RoutingError(RoutingErrorCode.INVALID_REQUEST, "invalid request: ${e.message}")
    }
    if (!request.start.confirmed) throw invalid("start location must be confirmed")
    return normalizeRequest(request)
}

/** Entfernt alle nicht vertraglich erlaubten Felder rekursiv (TS-Verhalten bei Fremdfeldern). */
private fun sanitizeRequest(obj: JsonObject, kind: String): JsonObject {
    val topKeys = mutableListOf(
        "kind", "version", "requestId", "planning", "start", "mandatoryStops", "interests", "criteria", "profile"
    )
    if (kind == "destination") topKeys.add("destination") else topKeys.add("targetDistanceM")

    val start = selectKeys(obj["start"] as JsonObject, listOf("lat", "lng", "source", "observedAt", "accuracyM", "confirmed"))
    val criteria = selectKeys(obj["criteria"] as JsonObject, listOf("hard", "surfacePreference", "wishes", "weights"))
    val weights = selectKeys(criteria["weights"] as JsonObject, listOf("asphalt", "nature", "flat"))
    val profile = selectKeys(
        obj["profile"] as JsonObject,
        listOf("bike", "batteryPercent", "batteryCapacityWh", "confirmedAt", "consentVersion")
    )
    val stops = (obj["mandatoryStops"] as? JsonArray)?.map { stop ->
        selectKeys(stop as JsonObject, listOf("lat", "lng"))
    }?.let(::JsonArray)

    val top = LinkedHashMap<String, JsonElement>()
    for (key in topKeys) {
        val value = obj[key] ?: continue
        top[key] = when (key) {
            "start" -> start
            "criteria" -> JsonObject(criteria.toMutableMap().apply { put("weights", weights) })
            "profile" -> profile
            "mandatoryStops" -> stops ?: value
            "destination" -> selectKeys(value as JsonObject, listOf("lat", "lng"))
            else -> value
        }
    }
    return JsonObject(top)
}

private fun selectKeys(obj: JsonObject, keys: List<String>): JsonObject =
    JsonObject(obj.filterKeys { it in keys })

/** Sortiert harte Kriterien wie der TS-Parser (`criteria.hard.sort()`) für stabile Hashes. */
internal fun normalizeRequest(request: RouteRequestV1): RouteRequestV1 {
    val sorted = request.criteria.hard.sortedBy { it.wireName }
    if (sorted == request.criteria.hard) return request
    val normalizedCriteria = request.criteria.copy(hard = sorted)
    return when (request) {
        is RouteRequestV1.Destination -> request.copy(criteria = normalizedCriteria)
        is RouteRequestV1.Roundtrip -> request.copy(criteria = normalizedCriteria)
    }
}

private fun requireKeys(obj: JsonObject, keys: List<String>) {
    for (key in keys) {
        if (key !in obj) throw invalid("missing required field '$key'")
    }
}

private fun invalid(message: String): RoutingError =
    RoutingError(RoutingErrorCode.INVALID_REQUEST, message)

@Suppress("unused")
private fun unusedCoordinateRef(point: Coordinate): Double = point.lat
