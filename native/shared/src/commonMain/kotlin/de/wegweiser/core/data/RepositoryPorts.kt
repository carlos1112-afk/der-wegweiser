package de.wegweiser.core.data

import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.core.wallet.WalletBalance
import kotlinx.serialization.Serializable

/**
 * Portable ports — Firebase, Ktor/Postgres, or fakes plug in behind these.
 * commonMain must not import Firebase/Google SDKs.
 */
interface AuthPort {
    suspend fun currentUserId(): String?
    suspend fun signOut()
}

interface ConsentPort {
    suspend fun hasOptIn(feature: ConsentFeature): Boolean
    suspend fun setOptIn(feature: ConsentFeature, granted: Boolean)
}

@Serializable
enum class ConsentFeature {
    rideHistory,
    personalization,
    communitySync,
    analytics,
}

interface RouteArchivePort {
    suspend fun saveValidated(route: ValidatedRouteV1)
    suspend fun listRecent(limit: Int): List<ValidatedRouteV1>
}

interface RoutingEnginePort {
    suspend fun plan(request: RoutePlanRequestV1): RoutingEngineResult
}

@Serializable
sealed class RoutingEngineResult {
    @Serializable
    data class Success(val routes: List<ValidatedRouteV1>) : RoutingEngineResult()

    @Serializable
    data class Failure(val code: String, val message: String) : RoutingEngineResult()
}

interface LocationPort {
    suspend fun lastKnown(): GeoPoint?
}

interface WalletPort {
    suspend fun balance(userId: String): WalletBalance
}

/** Marker for server/client config without secrets in source. */
@Serializable
data class BackendEndpoints(
    val apiBaseUrl: String,
    val routingBaseUrl: String? = null,
) {
    init {
        require(apiBaseUrl.startsWith("https://") || apiBaseUrl.startsWith("http://localhost") || apiBaseUrl.startsWith("http://127.0.0.1")) {
            "apiBaseUrl must be https or local http"
        }
    }
}
