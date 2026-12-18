package der.wegweiser.georouter.contracts

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/**
 * Einheitliche, strenge JSON-Konfiguration für alle Routing-Verträge.
 * Der Diskriminator heißt wie im TS-Vertrag `kind` (destination | roundtrip).
 */
val RoutingJson: Json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = false
    isLenient = false
    allowSpecialFloatingPointValues = false
    classDiscriminator = "kind"
}

/**
 * Wire-Form des TS-Typs `ValidatedRouteV1 = RouteCandidateV1 & {...}`:
 * alle Kandidatenfelder flach plus Validierungsfelder. Ein verschachteltes
 * `candidate`-Objekt wäre nicht mit Browser/Functions kompatibel.
 */
@Serializable
private data class ValidatedRouteSurrogate(
    val version: Int,
    val id: String,
    val requestId: String,
    val execution: ExecutionMode,
    val geometry: List<Coordinate>,
    val metrics: RouteMetricsV1,
    val maneuvers: List<ManeuverV1> = emptyList(),
    val provenance: RouteProvenance,
    val criteriaFindings: List<CriteriaFinding> = emptyList(),
    val validationVersion: Int,
    val guidanceCapability: GuidanceCapability,
    val contentHash: String,
    val requestHash: String
)

/** Serialisiert ValidatedRouteV1 flach wie im TS-Vertrag; Deserialisierung prüft alle Invarianten. */
object ValidatedRouteSerializer : KSerializer<ValidatedRouteV1> {
    private val surrogateSerializer = ValidatedRouteSurrogate.serializer()

    override val descriptor: SerialDescriptor = surrogateSerializer.descriptor

    override fun serialize(encoder: Encoder, value: ValidatedRouteV1) {
        val c = value.candidate
        encoder.encodeSerializableValue(
            surrogateSerializer,
            ValidatedRouteSurrogate(
                version = c.version,
                id = c.id,
                requestId = c.requestId,
                execution = c.execution,
                geometry = c.geometry,
                metrics = c.metrics,
                maneuvers = c.maneuvers,
                provenance = c.provenance,
                criteriaFindings = c.criteriaFindings,
                validationVersion = value.validationVersion,
                guidanceCapability = value.guidanceCapability,
                contentHash = value.contentHash,
                requestHash = value.requestHash
            )
        )
    }

    override fun deserialize(decoder: Decoder): ValidatedRouteV1 {
        val s = decoder.decodeSerializableValue(surrogateSerializer)
        val candidate = RouteCandidateV1(
            version = s.version,
            id = s.id,
            requestId = s.requestId,
            execution = s.execution,
            geometry = s.geometry,
            metrics = s.metrics,
            maneuvers = s.maneuvers,
            provenance = s.provenance,
            criteriaFindings = s.criteriaFindings
        )
        return ValidatedRouteV1.restore(
            candidate = candidate,
            validationVersion = s.validationVersion,
            guidanceCapability = s.guidanceCapability,
            contentHash = s.contentHash,
            requestHash = s.requestHash
        )
    }
}
