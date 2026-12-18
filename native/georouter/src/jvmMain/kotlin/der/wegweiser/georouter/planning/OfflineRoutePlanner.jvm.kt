package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1

/** JVM/Server: kein Offline-BRouter-Kernel. Ehrlich nicht verfügbar (fail-closed). */
actual class OfflineRoutePlanner actual constructor() : RoutePlanner {
    actual override val capabilities: RoutingCapabilitiesV1
        get() = throw UnsupportedOperationException("OfflineRoutePlanner is not available on JVM/server")
    actual override suspend fun isAvailable(): Boolean = false
    actual override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> =
        throw UnsupportedOperationException("OfflineRoutePlanner is not available on JVM/server")
    actual override suspend fun cancel() { }
}

actual fun currentTimeMs(): Long = System.currentTimeMillis()
