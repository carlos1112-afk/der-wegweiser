package de.wegweiser.core.geo

import kotlinx.serialization.Serializable

/** WGS84 point. No silent (0,0) defaults in contracts. */
@Serializable
data class GeoPoint(
    val lat: Double,
    val lon: Double,
) {
    init {
        require(lat in -90.0..90.0) { "lat out of range: $lat" }
        require(lon in -180.0..180.0) { "lon out of range: $lon" }
    }
}

@Serializable
data class BoundingBox(
    val southWest: GeoPoint,
    val northEast: GeoPoint,
)

/** Quality of a measured or derived metric — never invent a number when unknown. */
@Serializable
enum class MetricQuality {
    known,
    estimated,
    unknown,
}

/**
 * Value + provenance. Missing elevation/battery must stay [MetricQuality.unknown],
 * never a hardcoded fallback like `80 Wh` or `1.2 %`.
 */
@Serializable
data class MetricValue(
    val value: Double? = null,
    val unit: String,
    val quality: MetricQuality,
    val source: String? = null,
) {
    init {
        when (quality) {
            MetricQuality.unknown ->
                require(value == null) { "unknown metrics must not carry a value" }
            MetricQuality.known, MetricQuality.estimated ->
                require(value != null) { "$quality metrics require a value" }
        }
    }

    companion object {
        fun unknown(unit: String, source: String? = null) =
            MetricValue(value = null, unit = unit, quality = MetricQuality.unknown, source = source)

        fun known(value: Double, unit: String, source: String) =
            MetricValue(value = value, unit = unit, quality = MetricQuality.known, source = source)

        fun estimated(value: Double, unit: String, source: String) =
            MetricValue(value = value, unit = unit, quality = MetricQuality.estimated, source = source)
    }
}
