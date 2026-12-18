package de.wegweiser.core.routing

import de.wegweiser.core.geo.GeoPoint

/**
 * Google/Valhalla encoded polyline decoder (precision 1e-5 or 1e-6).
 * Source: public polyline algorithm; no invented geometry.
 */
object PolylineCodec {
    fun decode(encoded: String, precision: Int = 5): List<GeoPoint> {
        if (encoded.isEmpty()) return emptyList()
        var factor = 1.0
        repeat(precision) { factor *= 10.0 }
        val out = ArrayList<GeoPoint>()
        var index = 0
        var lat = 0
        var lon = 0
        while (index < encoded.length) {
            var result = 0
            var shift = 0
            var b: Int
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && index < encoded.length)
            val dlat = if ((result and 1) != 0) (result shr 1).inv() else result shr 1
            lat += dlat

            result = 0
            shift = 0
            if (index >= encoded.length) break
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && index < encoded.length)
            val dlon = if ((result and 1) != 0) (result shr 1).inv() else result shr 1
            lon += dlon

            out += GeoPoint(lat = lat / factor, lon = lon / factor)
        }
        return out
    }
}
