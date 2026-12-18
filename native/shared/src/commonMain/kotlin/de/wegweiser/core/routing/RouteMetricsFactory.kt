package de.wegweiser.core.routing

import de.wegweiser.core.geo.GeoMath
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricQuality
import de.wegweiser.core.geo.MetricValue

/**
 * Builds [RouteMetrics] without fake defaults.
 * Missing elevation/energy/wind stay [MetricQuality.unknown] — never 80 Wh or 1.2%.
 */
object RouteMetricsFactory {
    fun fromGeometry(
        geometry: List<GeoPoint>,
        durationSeconds: Double? = null,
        elevationGainMeters: Double? = null,
        elevationLossMeters: Double? = null,
        energyWh: Double? = null,
        headwindFactor: Double? = null,
        source: String,
        distanceIsKnown: Boolean = true,
    ): RouteMetrics {
        val length = GeoMath.pathLengthMeters(geometry)
        val distance = when {
            geometry.size < 2 -> MetricValue.unknown("m", source)
            distanceIsKnown && length > 0 -> MetricValue.known(length, "m", source)
            length > 0 -> MetricValue.estimated(length, "m", source)
            else -> MetricValue.unknown("m", source)
        }
        return RouteMetrics(
            distanceMeters = distance,
            durationSeconds = optionalMetric(durationSeconds, "s", source, estimatedOk = true),
            elevationGainMeters = optionalMetric(elevationGainMeters, "m", source, estimatedOk = true),
            elevationLossMeters = optionalMetric(elevationLossMeters, "m", source, estimatedOk = true),
            energyWh = optionalMetric(energyWh, "Wh", source, estimatedOk = true),
            headwindFactor = optionalMetric(headwindFactor, "ratio", source, estimatedOk = true),
        )
    }

    private fun optionalMetric(
        value: Double?,
        unit: String,
        source: String,
        estimatedOk: Boolean,
    ): MetricValue {
        if (value == null) return MetricValue.unknown(unit, source)
        return if (estimatedOk) {
            MetricValue.estimated(value, unit, source)
        } else {
            MetricValue.known(value, unit, source)
        }
    }
}
