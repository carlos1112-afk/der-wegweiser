package der.wegweiser.georouter.offline

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.geometry.BoundingBox

/** Prüft anhand des Manifests, ob Punkte in der Abdeckung geladener Pakete liegen. */
class CoverageChecker(private val packages: List<PackageInfo>) {
    private val boxes = packages.map {
        BoundingBox(it.minLat, it.maxLat, it.minLng, it.maxLng)
    }

    /** Achtung: BoundingBox-Abdeckung beweist nicht, dass alle Graphteile geladen sind. */
    fun isCovered(point: Coordinate): Boolean = boxes.any { point in it }

    fun uncovered(points: List<Coordinate>): List<Coordinate> = points.filterNot { isCovered(it) }
}
