package der.wegweiser.georouter.geometry

import der.wegweiser.georouter.contracts.Coordinate

data class BoundingBox(
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double
) {
    init {
        require(minLat in -90.0..90.0 && maxLat in -90.0..90.0 && minLat <= maxLat) { "lat bounds invalid" }
        require(minLng in -180.0..180.0 && maxLng in -180.0..180.0 && minLng <= maxLng) { "lng bounds invalid" }
    }

    operator fun contains(point: Coordinate): Boolean =
        point.lat in minLat..maxLat && point.lng in minLng..maxLng

    fun intersects(other: BoundingBox): Boolean =
        minLat <= other.maxLat && maxLat >= other.minLat &&
            minLng <= other.maxLng && maxLng >= other.minLng

    companion object {
        fun fromPoints(points: List<Coordinate>): BoundingBox {
            require(points.isNotEmpty()) { "fromPoints requires at least one point" }
            return BoundingBox(
                minLat = points.minOf { it.lat },
                maxLat = points.maxOf { it.lat },
                minLng = points.minOf { it.lng },
                maxLng = points.maxOf { it.lng }
            )
        }
    }
}
