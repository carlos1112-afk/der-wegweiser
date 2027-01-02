package de.wegweiser.app

import de.wegweiser.app.planning.CourseTracker
import de.wegweiser.app.planning.coordinatePair
import de.wegweiser.app.planning.positionGeoJson
import de.wegweiser.app.planning.riddenPart
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.geometry.Distance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapTraceTest {
    private val line = listOf(Coordinate(52.5, 13.4), Coordinate(52.501, 13.4), Coordinate(52.501, 13.402))

    @Test
    fun riddenPartEndsAtTheProgress() {
        val first = Distance.betweenM(line[0], line[1])
        assertEquals(first / 2, Distance.totalM(riddenPart(line, first / 2)), 0.5)
        assertEquals(3, riddenPart(line, first + 20).size)
        assertEquals(line, riddenPart(line, 1e6))
        listOf(0.0, -1.0, Double.NaN).forEach { assertTrue(riddenPart(line, it).isEmpty()) }
        assertTrue(riddenPart(line.take(1), 5.0).isEmpty())
    }

    @Test
    fun courseIsUnknownUntilReallyMoved() {
        val tracker = CourseTracker()
        assertNull(tracker.update(line[0]))
        assertNull(tracker.update(Coordinate(52.50002, 13.4)))
        assertEquals(0.0, tracker.update(line[1])!!, 0.5)
        assertEquals(0.0, tracker.update(Coordinate(52.50101, 13.40001))!!, 0.5)
        assertEquals(90.0, tracker.update(line[2])!!, 0.5)
        assertNull(tracker.update(null))
        assertNull(tracker.update(line[0]))
    }

    @Test
    fun unknownCourseIsNotSentToTheMap() {
        assertTrue("course" !in positionGeoJson(line[0]))
        assertTrue("\"course\":90.0" in positionGeoJson(line[0], 90.0))
    }

    @Test
    fun pastedPairFillsBothFields() {
        assertEquals("52.5200" to "13.4050", coordinatePair(" 52.5200, 13.4050 "))
        assertEquals("-33.86" to "-70.1", coordinatePair("-33.86 -70.1"))
        listOf("52.52", "52,52", "52.52,", "52,52 13,40", "a 1.0, 2.0").forEach { assertNull(coordinatePair(it), it) }
    }
}
