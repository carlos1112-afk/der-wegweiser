package de.wegweiser.app

import de.wegweiser.app.planning.positionGeoJson
import der.wegweiser.georouter.contracts.Coordinate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PositionGeoJsonTest {
    @Test
    fun withoutFixNoPointIsDrawn() {
        assertEquals("""{"type":"FeatureCollection","features":[]}""", positionGeoJson(null))
    }

    @Test
    fun pointUsesLongitudeBeforeLatitude() {
        assertTrue("\"coordinates\":[13.4,52.52]" in positionGeoJson(Coordinate(52.52, 13.4)))
    }
}
