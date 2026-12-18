package der.wegweiser.georouter.platform

import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.RouteLocation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.darwin.NSObject

actual class LocationProvider actual constructor() {
    private val manager = CLLocationManager()

    /**
     * Hält den Kotlin-Delegaten des aktiven Flows lebendig: die delegate-Property von
     * CLLocationManager besitzt den Delegaten nicht, und der Objective-C-Wrapper eines
     * Kotlin-Objekts existiert nur, solange das Kotlin-Objekt erreichbar ist.
     */
    private var activeDelegate: CLLocationManagerDelegateProtocol? = null

    actual val hasPermission: Boolean
        get() = manager.authorizationStatus == kCLAuthorizationStatusAuthorizedAlways ||
            manager.authorizationStatus == kCLAuthorizationStatusAuthorizedWhenInUse

    actual suspend fun requestPermission(): Boolean {
        if (!hasPermission) manager.requestWhenInUseAuthorization()
        return hasPermission
    }

    // CoreLocation kennt kein Aktualisierungsintervall; Updates kommen bei der
    // distanceFilter-Änderung. intervalMs wird daher nicht durchgereicht.
    actual fun locations(intervalMs: Long): Flow<RouteLocation> = callbackFlow {
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = 5.0
        val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
            override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
                val loc = didUpdateLocations.lastOrNull() as? CLLocation ?: return
                val accuracy = loc.horizontalAccuracy
                trySend(
                    RouteLocation(
                        lat = loc.coordinate.latitude,
                        lng = loc.coordinate.longitude,
                        source = LocationSource.GPS,
                        observedAt = (loc.timestamp.timeIntervalSince1970 * 1000.0).toLong(),
                        // GPS verlangt accuracyM in 0..1000: ungültige Messungen (< 0) und sehr
                        // grobe Fixes werden auf 1000 m begrenzt, statt den Callback werfen zu lassen.
                        accuracyM = if (accuracy >= 0.0) accuracy.coerceAtMost(1000.0) else 1000.0,
                        confirmed = true
                    )
                )
            }
        }
        manager.delegate = delegate
        activeDelegate = delegate
        manager.startUpdatingLocation()
        awaitClose {
            manager.stopUpdatingLocation()
            manager.delegate = null
            activeDelegate = null
        }
    }
}
