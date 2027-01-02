package de.wegweiser.app

import de.wegweiser.app.planning.RideHint
import de.wegweiser.app.planning.RideVoice
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import kotlin.test.Test
import kotlin.test.assertEquals

class RideVoiceTest {
    private val right = ManeuverV1(2, 530.0, ManeuverAction.TURN_RIGHT, "Rechts auf Hauptstraße abbiegen.")

    private fun left(inM: Double?, atM: Double = 500.0, then: ManeuverV1? = null) =
        RideHint.Turn(ManeuverAction.TURN_LEFT, "Links abbiegen.", inM, atM, then)

    private fun right(inM: Double?, then: ManeuverV1? = null) = RideHint.Turn(right.action, right.instruction, inM, right.distanceAlongM, then)

    private fun said(vararg hints: RideHint): List<String?> = RideVoice().let { voice -> hints.map { voice.next(it)?.text } }

    @Test
    fun turnIsSaidEarlyAndOnceMoreRightBefore() {
        assertEquals(
            listOf("In 480 Metern: Links abbiegen.", null, null, "Links abbiegen.", null),
            said(left(480.0), left(190.0), left(60.0), left(45.0), left(20.0)),
        )
        // Ab der zweiten Abbiegung kommt die frühe Ansage erst bei 200 m.
        assertEquals(
            listOf("Links abbiegen.", null, "In 190 Metern: Rechts auf Hauptstraße abbiegen.", null, "Rechts auf Hauptstraße abbiegen."),
            said(left(30.0), right(600.0), right(190.0), right(100.0), right(48.0)),
        )
    }

    @Test
    fun earlyHintIsSkippedWhenTheSecondWouldFollowAtOnce() {
        assertEquals(listOf("Links abbiegen.", null, "Rechts auf Hauptstraße abbiegen."), said(left(30.0), right(80.0), right(50.0)))
    }

    @Test
    fun closeFollowingTurnIsSaidTogetherAndNotRepeated() {
        assertEquals(
            listOf("Links abbiegen. Dann: Rechts auf Hauptstraße abbiegen.", null, null),
            said(left(40.0, then = right), right(28.0), right(5.0)),
        )
    }

    @Test
    fun threeTurnsInARowAreAllSaid() {
        val third = ManeuverV1(3, 560.0, ManeuverAction.TURN_LEFT, "Links auf Radweg abbiegen.")
        assertEquals(
            listOf("Links abbiegen. Dann: Rechts auf Hauptstraße abbiegen.", "Danach: Links auf Radweg abbiegen.", null),
            said(left(40.0, then = right), right(28.0, then = third), RideHint.Turn(third.action, third.instruction, 25.0, 560.0)),
        )
    }

    @Test
    fun sameTextAtAnotherPlaceIsSaidAgain() {
        assertEquals(listOf("Links abbiegen.", "Links abbiegen."), said(left(20.0, atM = 500.0), left(45.0, atM = 800.0)))
    }

    @Test
    fun arrivalIsNotClaimedBeforehand() {
        val arrive = { inM: Double -> RideHint.Turn(ManeuverAction.ARRIVE, "Ziel befindet sich auf der rechten Seite.", inM, 900.0) }
        assertEquals(
            listOf("In 150 Metern erreichst du dein Ziel.", null, "Du hast dein Ziel erreicht.", null),
            said(arrive(150.0), arrive(30.0), RideHint.Arrived, RideHint.Arrived),
        )
    }

    @Test
    fun nothingMoreIsSaidAfterArrival() {
        assertEquals(
            listOf("Du hast dein Ziel erreicht.", null, null, null, null),
            said(RideHint.Arrived, RideHint.OffRoute(45.0), RideHint.SignalLost, RideHint.Follow, left(40.0)),
        )
        val voice = RideVoice()
        voice.next(RideHint.Arrived)
        assertEquals("Links abbiegen.", voice.next(left(40.0), onWayBack = true)?.text)
    }

    @Test
    fun leavingAndFindingTheRouteIsSaidOnce() {
        assertEquals(
            listOf("Links abbiegen.", "Du bist neben der Route.", null, "Wieder auf der Route.", null),
            said(left(40.0), RideHint.OffRoute(40.0), RideHint.OffRoute(70.0), RideHint.Follow, RideHint.Follow),
        )
        // Zurück vor derselben Abbiegung gilt sie wieder.
        assertEquals(
            listOf("Links abbiegen.", "Du bist neben der Route.", "Wieder auf der Route. Links abbiegen."),
            said(left(40.0), RideHint.OffRoute(40.0), left(35.0)),
        )
    }

    @Test
    fun acceptedRejoinIsNotCalledBackOnRoute() {
        val voice = RideVoice()
        assertEquals("Du bist neben der Route.", voice.next(RideHint.OffRoute(40.0))?.text)
        // Der erste Standort nach der Übernahme liegt noch abseits, am Anfang des Wegs zurück.
        assertEquals("In 150 Metern: Links abbiegen.", voice.next(left(150.0), onWayBack = true)?.text)
        assertEquals(null, voice.next(RideHint.Follow))
        assertEquals("Du bist neben der Route.", voice.next(RideHint.OffRoute(40.0))?.text)
    }

    @Test
    fun onlyTheThirdTurnWaitsForTheRunningSentence() {
        val voice = RideVoice()
        assertEquals(false, voice.next(left(40.0, then = right))?.after)
        assertEquals(true, voice.next(right(28.0, then = ManeuverV1(3, 560.0, ManeuverAction.TURN_LEFT, "Links.")))?.after)
    }

    @Test
    fun lostSignalIsSaidOncePerDropoutAndRepeatsNoTurn() {
        assertEquals(
            listOf("Links abbiegen.", "Kein GPS-Signal.", null, null, "Kein GPS-Signal."),
            said(left(40.0), RideHint.SignalLost, RideHint.SignalLost, left(30.0), RideHint.SignalLost),
        )
    }

    @Test
    fun nothingIsSaidWithoutCertainty() {
        assertEquals(List(5) { null }, said(RideHint.NoFix, RideHint.Uncertain, RideHint.Follow, left(null), left(Double.NaN)))
    }

    @Test
    fun slashInStreetNamesIsNotReadOut() {
        val hint = RideHint.Turn(ManeuverAction.SLIGHT_RIGHT, "Leicht nach rechts auf Mühlendamm/B 1 abbiegen. Dann weiter auf B 1.", 40.0, 1.0)
        assertEquals(listOf<String?>("Leicht nach rechts auf Mühlendamm, B 1 abbiegen. Dann weiter auf B 1."), said(hint))
    }
}
