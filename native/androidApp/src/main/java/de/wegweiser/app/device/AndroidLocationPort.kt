package de.wegweiser.app.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import de.wegweiser.core.device.CloseablePort
import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.device.LocationUpdatesPort
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue

/**
 * Fused location adapter. Caller must hold ACCESS_FINE_LOCATION at runtime.
 * No mocked positions when permission is missing — updates simply do not flow.
 */
class AndroidLocationPort(private val context: Context) : LocationUpdatesPort {

    @SuppressLint("MissingPermission")
    override fun requestUpdates(callback: (LocationFix) -> Unit): CloseablePort {
        if (!hasLocationPermission(context)) {
            return CloseablePort { }
        }
        val client = LocationServices.getFusedLocationProviderClient(context)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .build()
        val locCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val accuracy = if (loc.hasAccuracy()) {
                    MetricValue.known(loc.accuracy.toDouble(), "m", "gps")
                } else {
                    MetricValue.unknown("m", "gps")
                }
                callback(
                    LocationFix(
                        point = GeoPoint(loc.latitude, loc.longitude),
                        accuracyMeters = accuracy,
                        timestampEpochMs = loc.time,
                        source = "fused",
                    ),
                )
            }
        }
        client.requestLocationUpdates(request, locCallback, Looper.getMainLooper())
        return CloseablePort { client.removeLocationUpdates(locCallback) }
    }

    companion object {
        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
    }
}
