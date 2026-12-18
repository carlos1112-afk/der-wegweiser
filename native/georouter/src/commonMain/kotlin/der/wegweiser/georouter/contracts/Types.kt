package der.wegweiser.georouter.contracts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ─── Koordinaten & Standort ─────────────────────────────────────────────────

@Serializable
data class Coordinate(val lat: Double, val lng: Double) {
    init {
        require(lat.isFinite() && lng.isFinite()) { "non-finite coordinate" }
        require(lat in -90.0..90.0) { "lat $lat out of range" }
        require(lng in -180.0..180.0) { "lng $lng out of range" }
    }
}

@Serializable
enum class LocationSource {
    @SerialName("gps") GPS,
    @SerialName("manual") MANUAL,
    @SerialName("saved") SAVED
}

@Serializable
data class RouteLocation(
    val lat: Double,
    val lng: Double,
    val source: LocationSource,
    val observedAt: Long,
    val accuracyM: Double? = null,
    val confirmed: Boolean
) {
    init {
        require(lat.isFinite() && lng.isFinite()) { "non-finite coordinate" }
        require(lat in -90.0..90.0) { "lat $lat out of range" }
        require(lng in -180.0..180.0) { "lng $lng out of range" }
        // Wie TS parseRouteRequest: 0..Number.MAX_SAFE_INTEGER ist zulässig.
        require(observedAt in 0..MAX_SAFE_TIMESTAMP) { "observedAt $observedAt outside safe timestamp range" }
        when (source) {
            LocationSource.GPS -> {
                requireNotNull(accuracyM) { "gps source requires accuracyM" }
                require(accuracyM in 0.0..1000.0) { "accuracyM $accuracyM out of range" }
            }
            LocationSource.MANUAL, LocationSource.SAVED -> {
                require(accuracyM == null) { "non-gps source must not carry accuracyM" }
            }
        }
    }
}

// ─── Profil & Kriterien ─────────────────────────────────────────────────────

@Serializable
data class ProfileSnapshotV1(
    val bike: String,
    val batteryPercent: Double?,
    val batteryCapacityWh: Double?,
    val confirmedAt: Long,
    val consentVersion: String
) {
    init {
        require(bike == "bicycle") { "unsupported bike profile '$bike'" }
        require(confirmedAt in 0..MAX_SAFE_TIMESTAMP) { "confirmedAt $confirmedAt outside safe timestamp range" }
        require(consentVersion.length in 1..128) { "invalid consentVersion" }
        batteryPercent?.let { require(it.isFinite() && it in 0.0..100.0) { "batteryPercent $it out of range" } }
        batteryCapacityWh?.let { require(it.isFinite() && it in 1.0..5000.0) { "batteryCapacityWh $it out of range" } }
    }
}

@Serializable
enum class HardCriterion {
    @SerialName("avoid_ferries") AVOID_FERRIES,
    @SerialName("avoid_unpaved") AVOID_UNPAVED;

    /** Wire-Wert wie im TS-Vertrag; unabhaengig vom Kotlin-Enum-Namen. */
    val wireName: String get() = when (this) {
        AVOID_FERRIES -> "avoid_ferries"
        AVOID_UNPAVED -> "avoid_unpaved"
    }
}

@Serializable
enum class SurfacePreference {
    @SerialName("asphalt") ASPHALT,
    @SerialName("gravel") GRAVEL,
    @SerialName("forest") FOREST,
    @SerialName("any") ANY
}

@Serializable
data class CriteriaWeightsV1(val asphalt: Double, val nature: Double, val flat: Double) {
    init {
        for (w in listOf(asphalt, nature, flat)) {
            require(w.isFinite() && w in 0.0..1.0) { "weight $w out of range [0,1]" }
        }
    }
}

@Serializable
data class CriteriaV1(
    val hard: List<HardCriterion>,
    val surfacePreference: SurfacePreference = SurfacePreference.ANY,
    val wishes: String = "",
    val weights: CriteriaWeightsV1
) {
    init {
        require(hard.size <= 2) { "at most 2 hard criteria" }
        require(hard.distinct().size == hard.size) { "duplicate hard criteria" }
        require(wishes.length <= RoutingLimits.MAX_WISHES) { "wishes too long" }
    }
}

// ─── Request ────────────────────────────────────────────────────────────────

@Serializable
enum class PlanningMode {
    @SerialName("standard") STANDARD,
    @SerialName("ai") AI
}

@Serializable
sealed class RouteRequestV1 {
    abstract val version: Int
    abstract val requestId: String
    abstract val planning: PlanningMode
    abstract val start: RouteLocation
    abstract val mandatoryStops: List<Coordinate>
    abstract val interests: List<String>
    abstract val criteria: CriteriaV1
    abstract val profile: ProfileSnapshotV1

    protected fun validateBase() {
        require(version == 1) { "unsupported request version $version" }
        require(requestId.length in 1..128) { "requestId must be 1..128 chars" }
        require(mandatoryStops.size <= RoutingLimits.MAX_STOPS) { "too many mandatory stops" }
        require(interests.size <= 40) { "too many interests" }
        require(interests.all { it.length in 1..128 }) { "invalid interest entry" }
        require(start.confirmed) { "start location must be confirmed" }
    }

    @Serializable
    @SerialName("destination")
    data class Destination(
        override val version: Int = 1,
        override val requestId: String,
        override val planning: PlanningMode,
        override val start: RouteLocation,
        val destination: Coordinate,
        override val mandatoryStops: List<Coordinate> = emptyList(),
        override val interests: List<String> = emptyList(),
        override val criteria: CriteriaV1,
        override val profile: ProfileSnapshotV1
    ) : RouteRequestV1() {
        init { validateBase() }
    }

    @Serializable
    @SerialName("roundtrip")
    data class Roundtrip(
        override val version: Int = 1,
        override val requestId: String,
        override val planning: PlanningMode,
        override val start: RouteLocation,
        val targetDistanceM: Int,
        override val mandatoryStops: List<Coordinate> = emptyList(),
        override val interests: List<String> = emptyList(),
        override val criteria: CriteriaV1,
        override val profile: ProfileSnapshotV1
    ) : RouteRequestV1() {
        init {
            validateBase()
            require(targetDistanceM in RoutingLimits.MIN_ROUNDTRIP_M..RoutingLimits.MAX_ROUNDTRIP_M) {
                "targetDistanceM $targetDistanceM out of range"
            }
        }
    }
}

// ─── Metriken & Manöver ─────────────────────────────────────────────────────

@Serializable
enum class MetricQuality {
    @SerialName("known") KNOWN,
    @SerialName("estimated") ESTIMATED,
    @SerialName("unknown") UNKNOWN
}

@Serializable
data class MetricV1(val value: Double?, val quality: MetricQuality, val source: String? = null) {
    init {
        when (quality) {
            MetricQuality.UNKNOWN -> {
                require(value == null) { "unknown metric must have null value" }
                require(source == null) { "unknown metric must have null source" }
            }
            MetricQuality.KNOWN, MetricQuality.ESTIMATED -> {
                requireNotNull(value) { "known/estimated metric requires value" }
                require(value.isFinite() && value >= 0.0 && value <= MAX_SAFE_INTEGER.toDouble()) {
                    "metric value $value invalid"
                }
                require(source != null && source.length in 1..256) { "metric source required" }
            }
        }
    }
}

@Serializable
data class RouteMetricsV1(
    val distanceM: MetricV1,
    val ascentM: MetricV1,
    val durationS: MetricV1,
    val energyWh: MetricV1
)

@Serializable
enum class ManeuverAction {
    @SerialName("straight") STRAIGHT,
    @SerialName("turn-left") TURN_LEFT,
    @SerialName("turn-right") TURN_RIGHT,
    @SerialName("slight-left") SLIGHT_LEFT,
    @SerialName("slight-right") SLIGHT_RIGHT,
    @SerialName("roundabout") ROUNDABOUT,
    @SerialName("arrive") ARRIVE
}

@Serializable
data class ManeuverV1(
    val geometryIndex: Int,
    val distanceAlongM: Double,
    val action: ManeuverAction,
    val instruction: String,
    val street: String? = null
) {
    init {
        require(geometryIndex >= 0) { "geometryIndex must be >= 0" }
        require(distanceAlongM.isFinite() && distanceAlongM >= 0.0) { "distanceAlongM invalid" }
        require(instruction.length in 1..1000) { "instruction length invalid" }
        street?.let { require(it.length in 1..256) { "street length invalid" } }
    }
}

// ─── Kandidat ───────────────────────────────────────────────────────────────

@Serializable
enum class ExecutionMode {
    @SerialName("online") ONLINE,
    @SerialName("local") LOCAL
}

@Serializable
enum class Engine {
    @SerialName("brouter") BROUTER,
    @SerialName("openrouteservice") OPENROUTESERVICE,
    // S1-Migration: Valhalla ist die Server-Engine in hot-chinchilla; ehrlich ergänzt,
    // kein Mapping auf ORS. Bestehende Hash-Vektoren (brouter/ors) bleiben unverändert.
    @SerialName("valhalla") VALHALLA
}

@Serializable
data class RouteProvenance(
    val engine: Engine,
    val engineVersion: String,
    val dataVersion: String,
    val profile: String
) {
    init {
        require(engineVersion.length in 1..128) { "engineVersion invalid" }
        require(dataVersion.length in 1..128) { "dataVersion invalid" }
        require(profile.length in 1..128) { "profile invalid" }
    }
}

@Serializable
enum class FindingStatus {
    @SerialName("satisfied") SATISFIED,
    @SerialName("violated") VIOLATED,
    @SerialName("unknown") UNKNOWN
}

@Serializable
data class CriteriaFinding(val criterion: String, val status: FindingStatus, val source: String) {
    init {
        require(criterion.length in 1..64) { "criterion invalid" }
        require(source.length in 1..256) { "finding source invalid" }
    }
}

@Serializable
data class RouteCandidateV1(
    val version: Int,
    val id: String,
    val requestId: String,
    val execution: ExecutionMode,
    val geometry: List<Coordinate>,
    val metrics: RouteMetricsV1,
    val maneuvers: List<ManeuverV1> = emptyList(),
    val provenance: RouteProvenance,
    val criteriaFindings: List<CriteriaFinding> = emptyList()
) {
    init {
        require(version == 1) { "unsupported candidate version $version" }
        require(id.length in 1..128) { "candidate id invalid" }
        require(requestId.length in 1..128) { "requestId invalid" }
        require(geometry.size in 2..RoutingLimits.MAX_POINTS) { "geometry point count ${geometry.size} invalid" }
        for (i in 1 until geometry.size) {
            require(kotlin.math.abs(geometry[i].lng - geometry[i - 1].lng) <= 180.0) { "antimeridian jump at index $i" }
        }
        require(criteriaFindings.size <= 64) { "too many criteria findings" }
    }
}

// ─── Validierte Route (Branded Type) ────────────────────────────────────────

@Serializable
enum class GuidanceCapability {
    @SerialName("track") TRACK,
    @SerialName("turn_by_turn") TURN_BY_TURN
}

/**
 * Kann nur über [RouteValidator.validate] bzw. [companion.create] erzeugt werden.
 * Deserialisierung erfolgt über [ValidatedRouteSerializer] und prüft Hash-Formate.
 */
@Serializable(with = ValidatedRouteSerializer::class)
class ValidatedRouteV1 private constructor(
    val candidate: RouteCandidateV1,
    val validationVersion: Int,
    val guidanceCapability: GuidanceCapability,
    val contentHash: String,
    val requestHash: String
) {
    val version: Int get() = candidate.version
    val id: String get() = candidate.id
    val requestId: String get() = candidate.requestId
    val geometry: List<Coordinate> get() = candidate.geometry
    val metrics: RouteMetricsV1 get() = candidate.metrics
    val maneuvers: List<ManeuverV1> get() = candidate.maneuvers

    companion object {
        private val HASH_REGEX = Regex("^[a-f0-9]{64}$")

        internal fun create(
            candidate: RouteCandidateV1,
            contentHash: String,
            requestHash: String
        ): ValidatedRouteV1 {
            require(HASH_REGEX.matches(contentHash)) { "contentHash is not a sha-256 hex string" }
            require(HASH_REGEX.matches(requestHash)) { "requestHash is not a sha-256 hex string" }
            val guidance = if (candidate.maneuvers.isNotEmpty()) GuidanceCapability.TURN_BY_TURN else GuidanceCapability.TRACK
            return ValidatedRouteV1(candidate, 1, guidance, contentHash, requestHash)
        }

        /** Nur für Deserialisierung: identische Prüfungen wie create(). */
        internal fun restore(
            candidate: RouteCandidateV1,
            validationVersion: Int,
            guidanceCapability: GuidanceCapability,
            contentHash: String,
            requestHash: String
        ): ValidatedRouteV1 {
            require(validationVersion == 1) { "unsupported validationVersion $validationVersion" }
            val expected = if (candidate.maneuvers.isEmpty()) GuidanceCapability.TRACK else GuidanceCapability.TURN_BY_TURN
            require(guidanceCapability == expected) { "guidanceCapability inconsistent with maneuvers" }
            return create(candidate, contentHash, requestHash)
        }
    }
}

// ─── Navigation Session ─────────────────────────────────────────────────────

@Serializable
data class NavigationSessionV1(
    val version: Int = 1,
    val sessionId: String,
    val originalRequest: RouteRequestV1,
    val originalRoute: ValidatedRouteV1,
    val connector: ValidatedRouteV1? = null,
    val progressM: Double = 0.0,
    val reachedMandatoryStopIndices: List<Int> = emptyList(),
    val lastPosition: RouteLocation? = null,
    val packageVersion: String? = null
) {
    init {
        require(version == 1) { "unsupported session version $version" }
        require(sessionId.isNotEmpty()) { "sessionId must not be empty" }
        require(progressM.isFinite() && progressM >= 0.0) { "progressM invalid" }
        require(reachedMandatoryStopIndices.all { it >= 0 }) { "stop index must be >= 0" }
    }
}

// ─── Fehler ─────────────────────────────────────────────────────────────────

@Serializable
enum class RoutingErrorCode {
    INVALID_REQUEST, CONSENT_REQUIRED, CANCELLED, UNAVAILABLE,
    OUTSIDE_COVERAGE, MISSING_SEGMENTS, INCOMPATIBLE_PACKAGE,
    INVALID_GEOMETRY, ENDPOINT_MISMATCH, VIA_ORDER_MISMATCH,
    DISTANCE_MISMATCH, UNSUPPORTED_CRITERIA, NO_MATCHING_ROUTE,
    PREMIUM_UNAVAILABLE, OFFLINE_UNAVAILABLE, IDEMPOTENCY_CONFLICT,
    INSUFFICIENT_BALANCE, ALREADY_READY, BUDGET_EXCEEDED,
    INVALID_START, UNSUPPORTED_CONSTRAINT, NO_RESULTS, NO_ROUTE,
    ROUTE_INVALID, MANEUVERS_UNAVAILABLE, MODEL_UNAVAILABLE,
    PREMIUM_REQUIRED, INSUFFICIENT_TOKENS, RATE_LIMITED,
    OFFLINE_GRAPH_MISSING, EXPIRED, RESULT_EXPIRED
}

class RoutingError(val code: RoutingErrorCode, message: String = code.name) : Exception(message)

inline fun <T> routingError(code: RoutingErrorCode, message: String = code.name): Nothing =
    throw RoutingError(code, message)

// ─── Limits ─────────────────────────────────────────────────────────────────

object RoutingLimits {
    const val MAX_STOPS = 5
    const val MAX_WISHES = 2000
    const val MAX_DISTANCE_M = 200_000.0
    const val MIN_ROUNDTRIP_M = 5_000
    const val MAX_ROUNDTRIP_M = 120_000
    const val MAX_POINTS = 100_000
    const val MAX_ARTIFACT_BYTES = 8 * 1024 * 1024
    const val SNAP_M = 50.0
    const val QUOTE_TTL_MS = 300_000L
    const val JOB_DEADLINE_MS = 180_000L
    const val DEFAULT_TOKEN_PRICE = 1
}

// ─── Capabilities ───────────────────────────────────────────────────────────

@Serializable
data class CoverageRegion(val id: String, val dataVersion: String)

@Serializable
data class RoutingCapabilitiesV1(
    val version: Int = 1,
    val coverage: List<CoverageRegion>,
    val profiles: List<String>,
    val hardCriteria: List<HardCriterion>,
    val localEngine: String?,
    val priceVersion: String,
    val freeEnabled: Boolean,
    val premiumEnabled: Boolean,
    val offlineEnabled: Boolean
)

// ─── Premium ────────────────────────────────────────────────────────────────

@Serializable
enum class PremiumJobState {
    @SerialName("queued") QUEUED,
    @SerialName("running") RUNNING,
    @SerialName("ready") READY,
    @SerialName("cancelled") CANCELLED,
    @SerialName("failed") FAILED,
    @SerialName("expired") EXPIRED
}

/** Aktuelle Einwilligungsversion wie im TS-Vertrag (ROUTING_CONSENT_VERSION). */
const val ROUTING_CONSENT_VERSION = 3

/** Obergrenze fuer Zeitstempel wie im TS-Vertrag (Number.MAX_SAFE_INTEGER). */
const val MAX_SAFE_INTEGER: Long = 9_007_199_254_740_991L
const val MAX_SAFE_TIMESTAMP: Long = MAX_SAFE_INTEGER

// ─── Rejoin ─────────────────────────────────────────────────────────────────

@Serializable
data class RejoinCandidate(val progressM: Double, val position: Coordinate) {
    init { require(progressM.isFinite() && progressM >= 0.0) { "progressM invalid" } }
}
