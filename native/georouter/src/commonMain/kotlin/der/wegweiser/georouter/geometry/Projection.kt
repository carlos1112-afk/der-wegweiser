package der.wegweiser.georouter.geometry

import der.wegweiser.georouter.contracts.Coordinate
import kotlin.math.PI
import kotlin.math.cos

data class ProjectionResult(
    val distanceM: Double,
    val progressM: Double,
    val segmentIndex: Int,
    val point: Coordinate
)

object Projection {
    private const val DEG_TO_RAD = PI / 180.0

    /**
     * Lokale Tangentenprojektion der Position auf das Segment a→b.
     * t wird auf [0,1] geklemmt; degenerierte Segmente (a == b) liefern t = 0.
     */
    fun projectSegment(
        position: Coordinate,
        a: Coordinate,
        b: Coordinate,
        startM: Double,
        index: Int
    ): ProjectionResult {
        val scaleY = DEG_TO_RAD * Distance.EARTH_RADIUS_M
        val scaleX = scaleY * cos(position.lat * DEG_TO_RAD)

        val ax = (a.lng - position.lng) * scaleX
        val ay = (a.lat - position.lat) * scaleY
        val dx = (b.lng - a.lng) * scaleX
        val dy = (b.lat - a.lat) * scaleY
        val lenSq = dx * dx + dy * dy

        val t = if (lenSq == 0.0) 0.0 else (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)

        val point = Coordinate(
            lat = a.lat + t * (b.lat - a.lat),
            lng = a.lng + t * (b.lng - a.lng)
        )

        // Fortschritt entlang des Segments über echte Geodäsik, damit er zu cumulative() passt.
        val segLen = Distance.betweenM(a, b)
        val progress = if (segLen == 0.0) startM else startM + Distance.betweenM(a, point)

        return ProjectionResult(
            distanceM = Distance.betweenM(position, point),
            progressM = progress,
            segmentIndex = index,
            point = point
        )
    }

    /**
     * Bestes Segment im Fortschrittsfenster [minProgressM, maxProgressM].
     * Gibt null zurück, wenn kein Segment im Fenster liegt.
     */
    fun projectRoute(
        position: Coordinate,
        geometry: List<Coordinate>,
        minProgressM: Double = 0.0,
        maxProgressM: Double = Double.POSITIVE_INFINITY
    ): ProjectionResult? {
        if (geometry.size < 2) return null
        val lengths = Distance.cumulative(geometry)
        var best: ProjectionResult? = null
        for (i in 0 until geometry.size - 1) {
            // Grobvorsortierung über Segmentgrenzen: nur Segmente, deren Intervall das Fenster schneidet.
            val segStart = lengths[i]
            val segEnd = lengths[i + 1]
            if (segEnd < minProgressM || segStart > maxProgressM) continue
            val proj = projectSegment(position, geometry[i], geometry[i + 1], lengths[i], i)
            if (proj.progressM < minProgressM || proj.progressM > maxProgressM) continue
            if (best == null || proj.distanceM < best!!.distanceM) best = proj
        }
        return best
    }
}
