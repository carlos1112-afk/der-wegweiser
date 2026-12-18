package de.wegweiser.core.routing

import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue
import kotlinx.serialization.Serializable

/**
 * GPX import is planning/archive only — never a verified ride and never turn-by-turn
 * without separate engine maneuvers.
 */
@Serializable
enum class TrackProvenance {
    gpx_import_legacy_unverified,
    recorded_ride,
    engine_route,
}

@Serializable
data class TrackArchiveEntry(
    val id: String,
    val name: String?,
    val geometry: List<GeoPoint>,
    val provenance: TrackProvenance,
    val elevationFromGpx: Boolean,
    /** GPX elevations are never promoted to verified RouteMetrics.known without DEM. */
    val displayDistanceMeters: MetricValue,
    val createdAtEpochMs: Long,
) {
    init {
        require(geometry.size >= 2 || provenance == TrackProvenance.gpx_import_legacy_unverified) {
            "recorded/engine tracks need geometry"
        }
        if (provenance == TrackProvenance.gpx_import_legacy_unverified && elevationFromGpx) {
            // elevation may exist on points but must not claim verified quality elsewhere
        }
    }
}

object GpxImport {
    /**
     * Minimal GPX trkpt parser (lat/lon attributes). Elevations noted but not verified.
     * Returns empty list on parse failure — caller must surface error, not invent path.
     */
    fun parseTrackPoints(gpxXml: String): GpxParseResult {
        if (gpxXml.isBlank()) {
            return GpxParseResult.Failure("empty_gpx")
        }
        val regex = Regex(
            """trkpt[^>]*\blat\s*=\s*"([^"]+)"[^>]*\blon\s*=\s*"([^"]+)"[^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        val altRegex = Regex(
            """trkpt[^>]*\blon\s*=\s*"([^"]+)"[^>]*\blat\s*=\s*"([^"]+)"[^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        val points = mutableListOf<GeoPoint>()
        var hasEle = gpxXml.contains("<ele>", ignoreCase = true)
        regex.findAll(gpxXml).forEach { m ->
            val lat = m.groupValues[1].toDoubleOrNull()
            val lon = m.groupValues[2].toDoubleOrNull()
            if (lat != null && lon != null) {
                runCatching { points += GeoPoint(lat, lon) }
            }
        }
        if (points.isEmpty()) {
            altRegex.findAll(gpxXml).forEach { m ->
                val lon = m.groupValues[1].toDoubleOrNull()
                val lat = m.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    runCatching { points += GeoPoint(lat, lon) }
                }
            }
        }
        if (points.size < 2) {
            return GpxParseResult.Failure("too_few_points")
        }
        return GpxParseResult.Ok(points = points, hadElevationTags = hasEle)
    }
}

sealed class GpxParseResult {
    data class Ok(val points: List<GeoPoint>, val hadElevationTags: Boolean) : GpxParseResult()
    data class Failure(val code: String) : GpxParseResult()
}
