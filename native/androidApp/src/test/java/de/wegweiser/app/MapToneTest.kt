package de.wegweiser.app

import de.wegweiser.app.planning.FOLLOW_ZOOM
import de.wegweiser.app.planning.MapTone
import de.wegweiser.app.planning.NEAR_ZOOM
import de.wegweiser.app.planning.routeStyleJson
import der.wegweiser.georouter.contracts.Coordinate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Rechnet nach, was der Raster-Shader von MapLibre aus den Farben der OSM-Kacheln macht. */
class MapToneTest {
    private val street = shown(0xFFFFFF)

    @Test
    fun streetsStandOutFromHousesAndGround() {
        assertTrue(contrast(street, shown(0xD9D0C9)) >= 2.2, "Häuser")
        assertTrue(contrast(street, shown(0xE0DFDF)) >= 1.5, "Wohngebiet")
        assertTrue(contrast(street, shown(0xAAD3DF)) >= 2.5, "Wasser")
        assertTrue(contrast(street, shown(0xBBBBBB)) >= 3.0, "Straßenrand")
    }

    @Test
    fun pathsStandOutFromGround() {
        val ground = shown(0xF2EFE9)
        assertTrue(contrast(shown(0xFA8072), ground) >= 4.5, "Fußweg")
        assertTrue(contrast(shown(0x0000FF), ground) >= 4.5, "Radweg")
    }

    @Test
    fun streetNamesKeepRidingContrastAndMapStaysDark() {
        assertTrue(contrast(shown(0x000000), street) >= 7.0, "Name auf Straße")
        listOf(0xFFFFFF, 0xF2EFE9, 0xD9D0C9, 0xAAD3DF, 0xCDEBB0).forEach { assertTrue(luminance(shown(it)) < 0.18, it.toString(16)) }
    }

    @Test
    fun ridingUsesLargeTilesThatShowStreetNames() = assertTrue(NEAR_ZOOM in 16..FOLLOW_ZOOM.toInt())

    /** Die Übersicht liegt unter den großen Kacheln, fragt aber nie nach feineren als diese. */
    @Test
    fun overviewStaysBelowNearTilesUntilTheyAreLoaded() {
        val style = routeStyleJson(listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41)))
        val overview = style.indexOf("\"id\":\"osm\"")
        val near = style.indexOf("\"id\":\"osm-near\"")
        assertTrue(overview in 0 until near)
        assertTrue("maxzoom" !in style.substring(overview, near))
        assertEquals(1, Regex("\"minzoom\":$NEAR_ZOOM,").findAll(style).count())
        assertEquals(1, Regex("\"tileSize\":256,\"maxzoom\":${NEAR_ZOOM + 1},").findAll(style).count())
        assertEquals(1, Regex("\"tileSize\":512,\"maxzoom\":19,").findAll(style).count())
    }

    /** Farbton um 180 Grad, dann Sättigung, Kontrast und Helligkeit in der Reihenfolge des Shaders. */
    private fun shown(rgb: Int): List<Double> {
        val c = listOf(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255).map { it / 255.0 }
        val mean = c.average()
        val turned = c.map { 2 * mean - it }
        val factor = 1 / (1 - MapTone.CONTRAST)
        return turned.map {
            val x = ((it + (mean - it) * -MapTone.SATURATION) - 0.5) * factor + 0.5
            (MapTone.AT_BLACK + (MapTone.AT_WHITE - MapTone.AT_BLACK) * x).coerceIn(0.0, 1.0)
        }
    }

    private fun luminance(c: List<Double>): Double =
        c.map { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }.let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }

    private fun contrast(a: List<Double>, b: List<Double>): Double =
        (max(luminance(a), luminance(b)) + 0.05) / (min(luminance(a), luminance(b)) + 0.05)
}
