package der.wegweiser.georouter.geometry

import der.wegweiser.georouter.contracts.Coordinate
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Distance {
    const val EARTH_RADIUS_M = 6_371_000.0
    private const val DEG_TO_RAD = PI / 180.0

    /** Haversine-Distanz in Metern. Identische Punkte ergeben exakt 0. */
    fun betweenM(a: Coordinate, b: Coordinate): Double {
        if (a.lat == b.lat && a.lng == b.lng) return 0.0
        val dLat = (b.lat - a.lat) * DEG_TO_RAD
        val dLng = (b.lng - a.lng) * DEG_TO_RAD
        val sinDLat = sin(dLat / 2)
        val sinDLng = sin(dLng / 2)
        val h = sinDLat * sinDLat +
            cos(a.lat * DEG_TO_RAD) * cos(b.lat * DEG_TO_RAD) * sinDLng * sinDLng
        val clamped = h.coerceIn(0.0, 1.0)
        return EARTH_RADIUS_M * 2 * asin(sqrt(clamped))
    }

    /** Kumulative Distanzen; Ergebnis hat geometry.size Einträge, beginnt mit 0. */
    fun cumulative(geometry: List<Coordinate>): List<Double> {
        if (geometry.isEmpty()) return emptyList()
        val result = ArrayList<Double>(geometry.size)
        result.add(0.0)
        for (i in 1 until geometry.size) {
            result.add(result[i - 1] + betweenM(geometry[i - 1], geometry[i]))
        }
        return result
    }

    fun totalM(geometry: List<Coordinate>): Double =
        if (geometry.size < 2) 0.0 else cumulative(geometry).last()
}
