package de.wegweiser.app

import de.wegweiser.core.ui.HudProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppConfigTest {
    @Test
    fun acceptsHttpsAndEmulatorHttp() {
        assertEquals("https://wegweiser.example", AppConfig.normalizeBaseUrl(" https://wegweiser.example/ "))
        assertEquals("https://wegweiser.example:8443/api", AppConfig.normalizeBaseUrl("https://wegweiser.example:8443/api/"))
        assertEquals(AppConfig.DEFAULT_BASE_URL, AppConfig.normalizeBaseUrl(AppConfig.DEFAULT_BASE_URL))
    }

    @Test
    fun rejectsCleartextAndMalformedAddresses() {
        listOf(
            "", "wegweiser.example", "http://wegweiser.example", "http://192.168.1.5:8080", "ftp://10.0.2.2",
            "https://", "https://a b", "https://user:pw@wegweiser.example", "https://wegweiser.example?x=1",
            "https://wegweiser.example:99999",
        ).forEach { assertNull(AppConfig.normalizeBaseUrl(it), it) }
    }

    @Test
    fun hudProfileSurvivesRoundTripAndRejectsGarbage() {
        HudProfile.entries.forEach { assertEquals(it, AppConfig.parseHudProfile(it.name)) }
        listOf(null, "", "BEELINE", "x").forEach { assertEquals(HudProfile.cockpit, AppConfig.parseHudProfile(it)) }
    }
}
