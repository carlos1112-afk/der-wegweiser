package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.HardCriterion
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.ValidatedRouteV1

/** Kein lokaler BRouter-Kernel auf iOS in V1: ausdrücklich nicht verfügbar, keine Ersatzroute. */
actual class OfflineRoutePlanner actual constructor() : RoutePlanner {
    actual override val capabilities: RoutingCapabilitiesV1 = RoutingCapabilitiesV1(
        version = 1, coverage = emptyList(), profiles = listOf("bicycle"),
        hardCriteria = listOf(HardCriterion.AVOID_FERRIES, HardCriterion.AVOID_UNPAVED),
        localEngine = null, priceVersion = "none",
        freeEnabled = false, premiumEnabled = false, offlineEnabled = false
    )

    actual override suspend fun isAvailable(): Boolean = false

    actual override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> =
        Result.failure(RoutingError(RoutingErrorCode.OFFLINE_UNAVAILABLE, "offline routing not available on iOS"))

    actual override suspend fun cancel() = Unit
}

actual fun currentTimeMs(): Long =
    (platform.Foundation.NSDate().timeIntervalSince1970 * 1000.0).toLong()
