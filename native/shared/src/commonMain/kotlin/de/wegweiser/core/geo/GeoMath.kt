package de.wegweiser.core.geo

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Pure geo helpers — no network, no invented routes. */
object GeoMath {
    private const val EARTH_RADIUS_M = 6_371_000.0

    private fun toRadians(deg: Double): Double = deg * PI / 180.0

    fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = toRadians(b.lat - a.lat)
        val dLon = toRadians(b.lon - a.lon)
        val lat1 = toRadians(a.lat)
        val lat2 = toRadians(b.lat)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1 - h))
    }

    fun pathLengthMeters(points: List<GeoPoint>): Double {
        if (points.size < 2) return 0.0
        var sum = 0.0
        for (i in 1 until points.size) {
            sum += haversineMeters(points[i - 1], points[i])
        }
        return sum
    }

    /**
     * Project [point] onto polyline; returns distance along path (m) and cross-track (m).
     * Returns null if polyline too short.
     */
    fun projectOntoPath(point: GeoPoint, path: List<GeoPoint>): PathProjection? {
        if (path.size < 2) return null
        var bestDist = Double.MAX_VALUE
        var bestAlong = 0.0
        var along = 0.0
        var bestIndex = 0
        for (i in 0 until path.lastIndex) {
            val a = path[i]
            val b = path[i + 1]
            val segLen = haversineMeters(a, b)
            val t = closestFraction(point, a, b)
            val proj = interpolate(a, b, t)
            val d = haversineMeters(point, proj)
            if (d < bestDist) {
                bestDist = d
                bestAlong = along + segLen * t
                bestIndex = i
            }
            along += segLen
        }
        return PathProjection(
            alongMeters = bestAlong,
            crossTrackMeters = bestDist,
            segmentIndex = bestIndex,
            totalPathMeters = along,
        )
    }

    private fun closestFraction(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
        val ax = a.lon
        val ay = a.lat
        val bx = b.lon
        val by = b.lat
        val dx = bx - ax
        val dy = by - ay
        if (dx == 0.0 && dy == 0.0) return 0.0
        val t = ((p.lon - ax) * dx + (p.lat - ay) * dy) / (dx * dx + dy * dy)
        return t.coerceIn(0.0, 1.0)
    }

    private fun interpolate(a: GeoPoint, b: GeoPoint, t: Double): GeoPoint =
        GeoPoint(
            lat = a.lat + (b.lat - a.lat) * t,
            lon = a.lon + (b.lon - a.lon) * t,
        )
}

data class PathProjection(
    val alongMeters: Double,
    val crossTrackMeters: Double,
    val segmentIndex: Int,
    val totalPathMeters: Double,
)
