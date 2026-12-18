package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1

/** Ein Planer berechnet aus einem validierten Request genau eine validierte Route. */
interface RoutePlanner {
    val capabilities: RoutingCapabilitiesV1
    suspend fun isAvailable(): Boolean
    suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1>
    suspend fun cancel()
}
