package de.wegweiser.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HudProfilesTest {
    @Test
    fun profilesSwitchAndRejectLowContrast() {
        val beeline = HudProfiles.tokens(HudProfile.beeline)
        val cockpit = HudProfiles.tokens(HudProfile.cockpit)
        assertTrue(beeline.profile != cockpit.profile)
        assertTrue(HudProfiles.accepts(beeline))
        assertTrue(HudProfiles.accepts(cockpit))
        val muddy = beeline.copy(foreground = 0xFF222222)
        assertTrue(!HudProfiles.accepts(muddy))
    }

    @Test
    fun noFakeNavigatingWithoutFix() {
        assertEquals(RideHudState.idle, HudProfiles.rideState(hasFix = false, rideStarted = false))
        assertEquals(RideHudState.waiting_for_fix, HudProfiles.rideState(hasFix = false, rideStarted = true))
        assertEquals(RideHudState.navigating, HudProfiles.rideState(hasFix = true, rideStarted = true))
    }
}
