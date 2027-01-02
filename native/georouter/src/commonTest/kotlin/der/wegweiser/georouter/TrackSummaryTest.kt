package der.wegweiser.georouter

import der.wegweiser.georouter.archive.GpsTrackPoint
import der.wegweiser.georouter.archive.summarize
import der.wegweiser.georouter.archive.trackPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TrackSummaryTest {
    /** [northM] Meter nördlich vom Start, [s] Sekunden nach Beginn. */
    private fun at(northM: Double, s: Int, accuracyM: Double? = 5.0) =
        GpsTrackPoint(52.52 + northM / 111_195.0, 13.405, TEST_TIME + s * 1_000L, accuracyM)

    @Test
    fun distanceAndTimeComeFromTheRealTrack() {
        val summary = assertNotNull(summarize((0..60).map { at(it * 20.0, it * 4) }))
        assertEquals(1_200.0, summary.distanceM, 5.0)
        assertEquals(240_000L, summary.durationMs)
        assertEquals(TEST_TIME, summary.startedAtMs)
    }

    @Test
    fun standingStillAddsNoDistance() {
        // Ampel: Der Standort zittert minutenlang um ein paar Meter.
        val wobble = (0..200).map { at(if (it % 2 == 0) 0.0 else 7.0, it * 2) }
        val summary = assertNotNull(summarize(wobble))
        assertEquals(0.0, summary.distanceM)
        assertEquals(400_000L, summary.durationMs)
    }

    @Test
    fun inaccurateFixesAndImpossibleJumpsAreLeftOut() {
        val track = listOf(at(0.0, 0), at(900.0, 2), at(300.0, 20, accuracyM = 80.0), at(250.0, 30, accuracyM = null), at(100.0, 40))
        assertEquals(2, trackPath(track).size)
        assertEquals(100.0, assertNotNull(summarize(track)).distanceM, 1.0)
    }

    @Test
    fun outlierAfterALongStopIsNotRidden() {
        val stop = (0..300).map { at(0.0, it * 2) }
        val back = (0..60).map { at(0.0, 604 + it * 2) }
        assertEquals(0.0, assertNotNull(summarize(stop + at(300.0, 602, accuracyM = 20.0) + back)).distanceM)
    }

    @Test
    fun ridingOnAfterAStopCounts() {
        val stop = (0..300).map { at(0.0, it * 2) }
        val ride = (1..50).map { at(it * 12.0, 600 + it * 2) }
        assertEquals(600.0, assertNotNull(summarize(stop + ride)).distanceM, 1.0)
    }

    @Test
    fun slowRidingStillCounts() {
        // 1 m je Sekunde liegt unter der Ungenauigkeit eines einzelnen Schritts, summiert sich aber.
        assertEquals(300.0, assertNotNull(summarize((0..300).map { at(it.toDouble(), it) })).distanceM, 12.0)
    }

    @Test
    fun nothingUsableMeansNoSummary() {
        assertNull(summarize(emptyList()))
        assertNull(summarize(listOf(at(0.0, 0, accuracyM = null), at(50.0, 10, accuracyM = 90.0))))
    }
}
