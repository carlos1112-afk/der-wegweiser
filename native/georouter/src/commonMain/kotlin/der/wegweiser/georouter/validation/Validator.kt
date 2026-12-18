package der.wegweiser.georouter.validation

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.FindingStatus
import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.RoutingLimits
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.geometry.Projection
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToJsonElement
import kotlin.math.abs

/**
 * Einziger Erzeuger von frisch validierten [ValidatedRouteV1]-Instanzen.
 * Reihenfolge der Prüfungen ist bewusst fest: Snapshot → Struktur/Bindung → Stopps →
 * Distanz → Rundtour → harte Kriterien → Manöver → Hash.
 */
object RouteValidator {

    suspend fun validate(
        request: RouteRequestV1,
        candidate: RouteCandidateV1,
        sha256: suspend (String) -> String = ::sha256Impl
    ): ValidatedRouteV1 {
        // Wie im TS-Parser: harte Kriterien stabil sortiert, damit requestHash plattformgleich ist.
        val normalizedRequest = normalizeRequest(request)
        // Snapshot vor dem ersten await: der Aufrufer kann seine mutable Liste danach nicht
        // mehr in die Hash- oder Validierungsgrundlage hineinändern (TOCTOU).
        val candidateSnapshot = snapshotCandidate(candidate)

        if (candidateSnapshot.requestId != normalizedRequest.requestId) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "requestId mismatch")
        }

        val geometry = candidateSnapshot.geometry
        val lengths = Distance.cumulative(geometry)
        val totalM = lengths.last()

        if (!totalM.isFinite() || totalM < 1.0 || totalM > RoutingLimits.MAX_DISTANCE_M) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "total distance $totalM out of range")
        }

        // Start-/Ziel-Bindung (Snap)
        val startPoint = Coordinate(normalizedRequest.start.lat, normalizedRequest.start.lng)
        val endPoint = when (normalizedRequest) {
            is RouteRequestV1.Destination -> normalizedRequest.destination
            is RouteRequestV1.Roundtrip -> startPoint
        }
        val startSnap = Distance.betweenM(startPoint, geometry.first())
        if (startSnap > RoutingLimits.SNAP_M) {
            throw RoutingError(RoutingErrorCode.ENDPOINT_MISMATCH, "start snap ${startSnap}m > ${RoutingLimits.SNAP_M}m")
        }
        val endSnap = Distance.betweenM(endPoint, geometry.last())
        if (endSnap > RoutingLimits.SNAP_M) {
            throw RoutingError(RoutingErrorCode.ENDPOINT_MISMATCH, "end snap ${endSnap}m > ${RoutingLimits.SNAP_M}m")
        }

        // Pflichtstopps in Reihenfolge
        validateMandatoryStops(normalizedRequest.mandatoryStops, geometry, lengths)

        // Distanz-Metrik vs. Geometrie (±5 %); eine unbekannte Distanz ist nicht akzeptierbar.
        val metricDistance = candidateSnapshot.metrics.distanceM.value
        if (metricDistance == null) {
            throw RoutingError(RoutingErrorCode.DISTANCE_MISMATCH, "distanceM metric is unknown")
        }
        val deviation = abs(metricDistance - totalM) / totalM
        if (deviation > 0.05) {
            throw RoutingError(
                RoutingErrorCode.DISTANCE_MISMATCH,
                "metric ${metricDistance}m vs geometry ${totalM}m (${(deviation * 100).toInt()}%)"
            )
        }

        // Rundtour: Soll-Distanz ±20 %
        if (normalizedRequest is RouteRequestV1.Roundtrip) {
            val roundtripDeviation = abs(totalM - normalizedRequest.targetDistanceM) / normalizedRequest.targetDistanceM
            if (roundtripDeviation > 0.20) {
                throw RoutingError(
                    RoutingErrorCode.NO_MATCHING_ROUTE,
                    "roundtrip ${totalM}m vs target ${normalizedRequest.targetDistanceM}m"
                )
            }
        }

        // Harte Kriterien müssen belegt erfüllt sein; Vergleich über den Wire-Wert.
        for (hard in normalizedRequest.criteria.hard) {
            val findings = candidateSnapshot.criteriaFindings.filter { it.criterion == hard.wireName }
            if (findings.isEmpty() || findings.any { it.status != FindingStatus.SATISFIED }) {
                throw RoutingError(RoutingErrorCode.UNSUPPORTED_CRITERIA, "hard criterion '${hard.wireName}' not satisfied")
            }
        }

        // Manöver: Indizes, Reihenfolge, Distanzbezug zur Geometrie (±5 m)
        var prevAlong = -1.0
        for (m in candidateSnapshot.maneuvers) {
            if (m.geometryIndex !in geometry.indices) {
                throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "maneuver geometryIndex ${m.geometryIndex} out of bounds")
            }
            if (m.distanceAlongM > totalM || m.distanceAlongM < prevAlong) {
                throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "maneuver distanceAlongM invalid or unordered")
            }
            val indexDist = lengths[m.geometryIndex]
            if (abs(m.distanceAlongM - indexDist) > 5.0) {
                throw RoutingError(
                    RoutingErrorCode.INVALID_GEOMETRY,
                    "maneuver distanceAlongM ${m.distanceAlongM} vs geometry ${indexDist}"
                )
            }
            prevAlong = m.distanceAlongM
        }

        // Hashes über kanonische JSON-Repräsentation des Snapshots bzw. normalisierten Requests.
        val contentHash = sha256(canonicalOf(candidateSnapshot))
        val requestHash = sha256(canonicalOf(normalizedRequest))
        if (!isSha256Hex(contentHash) || !isSha256Hex(requestHash)) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "sha256 implementation returned invalid hex")
        }

        val route = ValidatedRouteV1.create(candidateSnapshot, contentHash, requestHash)
        ValidatedRouteRegistry.register(route)
        return route
    }

    /**
     * Revalidiert eine geladene Route gegen ihren gespeicherten Hash, ohne neue Registrierung.
     * Liefert false bei Hash-Abweichung oder Strukturfehler.
     */
    suspend fun verifyIntegrity(route: ValidatedRouteV1): Boolean {
        if (!checkArtifactSize(route)) return false
        val contentHash = try {
            sha256Impl(canonicalOf(route.candidate))
        } catch (_: Exception) {
            return false
        }
        return contentHash == route.contentHash
    }

    /** Serialisierte Größe gegen das Artefaktlimit prüfen (UTF-8 Bytes). */
    fun checkArtifactSize(route: ValidatedRouteV1): Boolean {
        val bytes = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route).encodeToByteArray()
        return bytes.size <= RoutingLimits.MAX_ARTIFACT_BYTES
    }

    private fun snapshotCandidate(candidate: RouteCandidateV1): RouteCandidateV1 {
        val encoded = try {
            RoutingJson.encodeToString(RouteCandidateV1.serializer(), candidate)
        } catch (e: Exception) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "candidate not serializable: ${e.message}")
        }
        if (encoded.encodeToByteArray().size > RoutingLimits.MAX_ARTIFACT_BYTES) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "candidate artifact exceeds size limit")
        }
        return try {
            RoutingJson.decodeFromString(RouteCandidateV1.serializer(), encoded)
        } catch (e: Exception) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "candidate snapshot invalid: ${e.message}")
        }
    }

    private fun validateMandatoryStops(
        stops: List<Coordinate>,
        geometry: List<Coordinate>,
        lengths: List<Double>
    ) {
        var progress = 0.0
        for (stop in stops) {
            var found: Double? = null
            for (i in 0 until geometry.size - 1) {
                val proj = Projection.projectSegment(stop, geometry[i], geometry[i + 1], lengths[i], i)
                if (proj.distanceM <= RoutingLimits.SNAP_M && proj.progressM >= progress &&
                    (found == null || proj.progressM < found)
                ) {
                    found = proj.progressM
                }
            }
            if (found == null) {
                throw RoutingError(
                    RoutingErrorCode.VIA_ORDER_MISMATCH,
                    "mandatory stop (${stop.lat}, ${stop.lng}) not on route after progress $progress"
                )
            }
            progress = found
        }
    }

    private suspend fun sha256Impl(input: String): String = sha256(input)
}

// canonicalOf: kanonischer String eines serialisierbaren Wertes.
inline fun <reified T> canonicalOf(value: T): String =
    canonicalJson(RoutingJson.encodeToJsonElement(value))
