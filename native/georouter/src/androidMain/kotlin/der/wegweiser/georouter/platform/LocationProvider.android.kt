package der.wegweiser.georouter.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.RouteLocation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

actual class LocationProvider actual constructor() {
    private val context get() = requireNotNull(appContext) { "LocationProvider.init(context) not called" }

    actual val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Permission-Dialog braucht eine Activity; dieser Service-Kontext kann ihn nicht auslösen.
     * Der Aufrufer muss die Berechtigung vorab anfordern und hier den aktuellen Stand lesen.
     */
    actual suspend fun requestPermission(): Boolean = hasPermission

    actual fun locations(intervalMs: Long): Flow<RouteLocation> = callbackFlow {
        if (!hasPermission) {
            close(IllegalStateException("location permission missing"))
            return@callbackFlow
        }
        val client = LocationServices.getFusedLocationProviderClient(context)
        val request = LocationRequest.Builder(intervalMs.coerceAtLeast(1_000L))
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                val rawAccuracy = location.accuracy.toDouble()
                // RouteLocation verlangt 0..1000 m; unplausible Fixes nicht in eine Exception laufen lassen.
                val accuracy = if (rawAccuracy.isFinite()) rawAccuracy.coerceIn(0.0, 1000.0) else 1000.0
                val observedAt = if (location.time > 0L) location.time else System.currentTimeMillis()
                val fix = try {
                    RouteLocation(
                        lat = location.latitude,
                        lng = location.longitude,
                        source = LocationSource.GPS,
                        observedAt = observedAt,
                        accuracyM = accuracy,
                        confirmed = true
                    )
                } catch (_: Exception) {
                    return
                }
                trySend(fix)
            }
        }
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        awaitClose { client.removeLocationUpdates(callback) }
    }

    companion object {
        @Volatile private var appContext: Context? = null
        fun init(context: Context) { appContext = context.applicationContext }
    }
}
