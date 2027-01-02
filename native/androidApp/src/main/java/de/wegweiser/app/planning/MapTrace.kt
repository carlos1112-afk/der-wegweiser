package de.wegweiser.app.planning

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.geometry.Distance
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Der schon gefahrene Teil von [points] bis [progressM], das angefangene Stück anteilig. */
internal fun riddenPart(points: List<Coordinate>, progressM: Double): List<Coordinate> {
    if (points.size < 2 || !progressM.isFinite() || progressM <= 0.0) return emptyList()
    val lengths = Distance.cumulative(points)
    val next = lengths.indexOfFirst { it > progressM }
    if (next < 0) return points
    val from = points[next - 1]
    val to = points[next]
    val t = (progressM - lengths[next - 1]) / (lengths[next] - lengths[next - 1])
    return points.take(next) + Coordinate(from.lat + t * (to.lat - from.lat), from.lng + t * (to.lng - from.lng))
}

/**
 * Fahrtrichtung aus wirklich zurückgelegtem Weg. Unter [MIN_MOVE_M] ist es GPS-Rauschen: Die letzte
 * Richtung bleibt, und vor der ersten Bewegung ist sie unbekannt (null).
 */
internal class CourseTracker {
    private var from: Coordinate? = null
    var course: Double? = null
        private set

    fun update(position: Coordinate?): Double? {
        if (position == null) {
            from = null
            course = null
            return null
        }
        val start = from
        if (start == null) {
            from = position
        } else if (Distance.betweenM(start, position) >= MIN_MOVE_M) {
            course = bearing(start, position)
            from = position
        }
        return course
    }

    private fun bearing(a: Coordinate, b: Coordinate): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val d = Math.toRadians(b.lng - a.lng)
        val degrees = Math.toDegrees(atan2(sin(d) * cos(lat2), cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(d)))
        return (degrees + 360.0) % 360.0
    }

    companion object {
        const val MIN_MOVE_M = 6.0
    }
}
