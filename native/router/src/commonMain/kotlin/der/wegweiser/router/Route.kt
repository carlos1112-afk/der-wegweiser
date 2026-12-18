package der.wegweiser.router

import kotlinx.serialization.Serializable

// ─── Helper Types ────────────────────────────────────────────────────────────

@Serializable
data class Coordinate(
    val lat: Double,
    val lng: Double
) {
    init {
        require(lat.isFinite() && lng.isFinite()) { "coordinate must be finite" }
        require(lat in -90.0..90.0) { "lat must be in [-90, 90], got $lat" }
        require(lng in -180.0..180.0) { "lng must be in [-180, 180], got $lng" }
    }
}

@Serializable
data class RouteCriteria(
    val maxDistanceKm: Double? = null,
    val maxDurationMin: Int? = null,
    val avoidHighways: Boolean = false,
    val avoidTolls: Boolean = false,
    val surfacePreference: SurfacePreference = SurfacePreference.ANY,
    val elevationGainMax: Double? = null
)

@Serializable
enum class SurfacePreference {
    ANY,
    PAVED,
    UNPAVED,
    MIXED
}

@Serializable
enum class TourTheme {
    SCENIC,
    HISTORIC,
    GASTRONOMY,
    NATURE,
    URBAN,
    CUSTOM
}

@Serializable
enum class DeepLinkSource {
    SHARE_SHEET,
    QR_CODE,
    NFC,
    UNIVERSAL_LINK,
    APP_SHORTCUT,
    NOTIFICATION
}

@Serializable
data class RouteReference(val id: String) {
    init {
        require(id.isNotBlank() && id.length <= 128) { "route reference id must be 1..128 chars" }
    }
}

// ─── Route Sealed Class ──────────────────────────────────────────────────────

@Serializable
sealed class Route {
    @Serializable
    data object StartScreen : Route()

    @Serializable
    data class SimpleRoutePlanner(
        val preselectedDestination: Coordinate? = null
    ) : Route()

    @Serializable
    data class AdvancedRoutePlanner(
        val initialStops: List<Coordinate> = emptyList(),
        val initialCriteria: RouteCriteria? = null
    ) : Route()

    @Serializable
    data class TodayTour(
        val suggestedDistanceM: Int? = null,
        val suggestedTheme: TourTheme? = null
    ) : Route() {
        init {
            suggestedDistanceM?.let { require(it in 1..500_000) { "suggestedDistanceM $it out of range" } }
        }
    }

    @Serializable
    data class MapView(
        val route: RouteReference,
        val startNavigation: Boolean = false
    ) : Route()

    @Serializable
    data class ActiveNavigation(val sessionId: String) : Route() {
        init { require(sessionId.isNotBlank() && sessionId.length <= 128) { "sessionId invalid" } }
    }

    @Serializable
    data class RoutePreview(
        val requestId: String,
        val candidates: List<RouteReference> = emptyList()
    ) : Route() {
        init { require(requestId.isNotBlank() && requestId.length <= 128) { "requestId invalid" } }
    }

    @Serializable
    data class RideSummary(val sessionId: String) : Route() {
        init { require(sessionId.isNotBlank() && sessionId.length <= 128) { "sessionId invalid" } }
    }

    // === MODALE DIALOGE ===
    @Serializable
    data object SearchModal : Route()

    @Serializable
    data object ScannerModal : Route()

    @Serializable
    data object EmergencyRangeModal : Route()

    @Serializable
    data object GpxImportModal : Route()

    @Serializable
    data class ConsentModal(
        val version: String,
        val required: Boolean
    ) : Route() {
        init { require(version.isNotBlank() && version.length <= 128) { "consent version invalid" } }
    }

    @Serializable
    data object AuthModal : Route()

    @Serializable
    data object VoiceSettingsModal : Route()

    // === ARCHIV & EINSTELLUNGEN ===
    @Serializable
    data object RouteArchive : Route()

    @Serializable
    data object Settings : Route()

    @Serializable
    data class LegalDocument(val documentId: String) : Route() {
        init { require(documentId in setOf("privacy", "terms", "imprint")) { "unknown legal document '$documentId'" } }
    }

    @Serializable
    data object ProfileEditor : Route()

    @Serializable
    data object OfflinePackageManager : Route()

    @Serializable
    data class OfflinePackageDetail(val packageId: String) : Route() {
        init { require(packageId.isNotBlank() && packageId.length <= 128) { "packageId invalid" } }
    }

    @Serializable
    data class ExternalRoute(val uri: String) : Route() {
        init { require(uri.isNotBlank()) { "external uri must not be blank" } }
    }
}

/** Stabiler Typname ohne Reflection (auf allen KMP-Zielen verfuegbar). */
internal fun Route.typeName(): String = when (this) {
    is Route.StartScreen -> "StartScreen"
    is Route.SimpleRoutePlanner -> "SimpleRoutePlanner"
    is Route.AdvancedRoutePlanner -> "AdvancedRoutePlanner"
    is Route.TodayTour -> "TodayTour"
    is Route.MapView -> "MapView"
    is Route.ActiveNavigation -> "ActiveNavigation"
    is Route.RoutePreview -> "RoutePreview"
    is Route.RideSummary -> "RideSummary"
    is Route.SearchModal -> "SearchModal"
    is Route.ScannerModal -> "ScannerModal"
    is Route.EmergencyRangeModal -> "EmergencyRangeModal"
    is Route.GpxImportModal -> "GpxImportModal"
    is Route.ConsentModal -> "ConsentModal"
    is Route.AuthModal -> "AuthModal"
    is Route.VoiceSettingsModal -> "VoiceSettingsModal"
    is Route.RouteArchive -> "RouteArchive"
    is Route.Settings -> "Settings"
    is Route.LegalDocument -> "LegalDocument"
    is Route.ProfileEditor -> "ProfileEditor"
    is Route.OfflinePackageManager -> "OfflinePackageManager"
    is Route.OfflinePackageDetail -> "OfflinePackageDetail"
    is Route.ExternalRoute -> "ExternalRoute"
}
