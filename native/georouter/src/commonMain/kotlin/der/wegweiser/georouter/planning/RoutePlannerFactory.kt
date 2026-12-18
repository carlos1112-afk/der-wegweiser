package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.HardCriterion
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.platform.HttpClient

/** Baut die Planer-Kette nach Capabilities und Plattform. */
object RoutePlannerFactory {

    data class Planners(
        val free: RoutePlanner,
        val premium: RoutePlanner?,
        val offline: RoutePlanner?,
        val capabilities: RoutingCapabilitiesV1
    )

    fun create(
        httpClient: HttpClient,
        freeEndpoint: String,
        capabilities: RoutingCapabilitiesV1,
        premiumBackend: PremiumRoutePlanner.PremiumBackend? = null,
        offlinePlanner: RoutePlanner? = null,
        engineVersion: String = "pinned",
        dataVersion: String = "pinned"
    ): Planners {
        val free = FreeRoutePlanner(httpClient, freeEndpoint, capabilities, engineVersion, dataVersion)
        val premium = if (capabilities.premiumEnabled && premiumBackend != null) {
            PremiumRoutePlanner(premiumBackend, capabilities)
        } else null
        val offline = if (capabilities.offlineEnabled) offlinePlanner else null
        return Planners(free, premium, offline, capabilities)
    }

    fun coordinator(planners: Planners): RouteCoordinator =
        RouteCoordinator(planners.capabilities, planners.free, planners.premium, planners.offline)

    @Suppress("unused")
    private val supportedHardCriteria = listOf(HardCriterion.AVOID_FERRIES, HardCriterion.AVOID_UNPAVED)
}
