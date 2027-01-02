package de.wegweiser.app

import de.wegweiser.app.ui.WegweiserIcons
import der.wegweiser.georouter.contracts.ManeuverAction
import kotlin.test.Test
import kotlin.test.assertEquals

class WegweiserIconsTest {
    @Test
    fun everyManeuverHasItsOwnSymbolAndLabel() {
        val actions = ManeuverAction.entries
        assertEquals(actions.size, actions.map { WegweiserIcons.maneuver(it).name }.toSet().size)
        assertEquals(actions.size, actions.map { WegweiserIcons.maneuverLabel(it) }.toSet().size)
    }
}
