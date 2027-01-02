package de.wegweiser.app

import de.wegweiser.app.planning.Cue
import de.wegweiser.app.planning.RideCues
import de.wegweiser.app.planning.RideHint
import de.wegweiser.app.planning.rideNotice
import de.wegweiser.app.ui.Proximity
import der.wegweiser.georouter.contracts.ManeuverAction
import kotlin.test.Test
import kotlin.test.assertEquals

class RideCuesTest {
    private fun left(inM: Double?) = RideHint.Turn(ManeuverAction.TURN_LEFT, "Links abbiegen", inM)

    private fun cues(vararg hints: RideHint): List<Cue?> = RideCues().let { cues -> hints.map(cues::next) }

    @Test
    fun turnIsFeltOnceWhenItGetsClose() {
        assertEquals(
            listOf(null, null, null, Cue.TURN_CLOSE, null, null),
            cues(RideHint.NoFix, left(240.0), left(60.0), left(48.0), left(30.0), left(2.0)),
        )
    }

    @Test
    fun nextTurnWithSameTextIsANewEvent() {
        assertEquals(listOf(null, Cue.TURN_CLOSE, Cue.TURN_CLOSE), cues(left(300.0), left(20.0), left(45.0)))
    }

    @Test
    fun shortDropoutDoesNotRepeatTurnOrOffRoute() {
        assertEquals(
            listOf(null, Cue.TURN_CLOSE, null, null, Cue.OFF_ROUTE, null, null, null),
            cues(
                left(90.0), left(40.0), RideHint.Uncertain, left(35.0), RideHint.OffRoute(40.0), RideHint.SignalLost,
                RideHint.OffRoute(60.0), RideHint.OffRoute(80.0),
            ),
        )
    }

    @Test
    fun leavingTheRouteAgainIsANewEvent() {
        assertEquals(
            listOf(null, Cue.OFF_ROUTE, null, Cue.OFF_ROUTE),
            cues(RideHint.Follow, RideHint.OffRoute(50.0), RideHint.RejoinTaken, RideHint.OffRoute(50.0)),
        )
    }

    @Test
    fun arrivalIsFeltOnce() {
        assertEquals(listOf(null, Cue.ARRIVED, null), cues(RideHint.Follow, RideHint.Arrived, RideHint.Arrived))
    }

    @Test
    fun openingTheScreenIsNoEvent() {
        listOf(left(10.0), RideHint.OffRoute(50.0), RideHint.Arrived).forEach { assertEquals(listOf(null, null), cues(it, it)) }
    }

    @Test
    fun straightAheadAndUnknownDistanceStayQuiet() {
        val straight = RideHint.Turn(ManeuverAction.STRAIGHT, "Weiter.", 10.0)
        assertEquals(listOf<Cue?>(null, null, null), cues(RideHint.NoFix, straight, left(null)))
    }

    @Test
    fun proximityFollowsRealDistance() {
        mapOf(null to Proximity.FAR, Double.NaN to Proximity.FAR, 200.1 to Proximity.FAR, 200.0 to Proximity.NEAR, 50.1 to Proximity.NEAR, 50.0 to Proximity.CLOSE)
            .forEach { (m, step) -> assertEquals(step, Proximity.of(m), "$m") }
        assertEquals(Proximity.NEAR, Proximity.urgency(ManeuverAction.STRAIGHT, 5.0))
        assertEquals(listOf(0f, 0f, 0.5f, 1f, 1f), listOf(null, 900.0, 100.0, 0.0, -3.0).map(Proximity::approach))
    }

    @Test
    fun noticeNamesATurnOnlyWhenItIsNext() {
        assertEquals("Der Route folgen" to "Rest", rideNotice(left(900.0), "Rest"))
        assertEquals("Links abbiegen" to "Rest", rideNotice(left(150.0), "Rest"))
        assertEquals("Gleich am Ziel", rideNotice(RideHint.Turn(ManeuverAction.ARRIVE, "Ziel erreicht.", 90.0), "Rest").first)
        assertEquals("Kein GPS-Signal", rideNotice(RideHint.SignalLost, "Rest").first)
    }
}
