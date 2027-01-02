package de.wegweiser.app

import de.wegweiser.app.ui.Format
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {
    @Test
    fun distanceIsReadableAcrossUnitBoundaries() {
        mapOf(
            0.0 to "0 m", 7.4 to "7 m", 49.4 to "49 m", 123.0 to "120 m", 994.9 to "990 m",
            995.0 to "1,0 km", 3_449.0 to "3,4 km", 99_940.0 to "99,9 km", 99_960.0 to "100 km", 120_400.0 to "120 km",
        ).forEach { (m, text) -> assertEquals(text, Format.distance(m)) }
    }

    @Test
    fun durationIsReadable() {
        mapOf(20.0 to "unter 1 min", 60.0 to "1 min", 3_569.0 to "59 min", 3_600.0 to "1 h", 5_100.0 to "1 h 25 min")
            .forEach { (s, text) -> assertEquals(text, Format.duration(s)) }
    }

    @Test
    fun missingValuesAreNeverInvented() {
        listOf(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0).forEach {
            assertEquals(Format.UNKNOWN, Format.distance(it))
            assertEquals(Format.UNKNOWN, Format.duration(it))
        }
        assertEquals("unbekannt", Format.metric(MetricV1(null, MetricQuality.UNKNOWN), Format::distance))
        assertEquals("ca. 2,0 km", Format.metric(MetricV1(2_000.0, MetricQuality.ESTIMATED, "x"), Format::distance))
        assertEquals("2,0 km", Format.metric(MetricV1(2_000.0, MetricQuality.KNOWN, "x"), Format::distance))
    }

    @Test
    fun daysAreRelativeAndGerman() {
        val berlin = ZoneId.of("Europe/Berlin")
        val now = 1_798_875_660_000L // 2. Januar 2027, 08:41
        val day = 86_400_000L
        assertEquals("08:41", Format.time(now, berlin))
        assertEquals("Heute", Format.day(now, now, berlin))
        assertEquals("Gestern", Format.day(now - day, now, berlin))
        assertEquals("30. Dezember 2026", Format.day(now - 3 * day, now, berlin))
        assertEquals("Samstag, 2. Januar", Format.day(now, now + 5 * day, berlin))
    }

    @Test
    fun unitsAreSpokenAsWords() {
        mapOf(
            "200 m" to "200 Meter", "ca. 2,0 km" to "circa 2,0 Kilometer", "1 h 1 min" to "1 Stunde 1 Minute",
            "2 h 25 min" to "2 Stunden 25 Minuten", "unbekannt" to "unbekannt", "08:41" to "08:41",
        ).forEach { (text, spoken) -> assertEquals(spoken, Format.spoken(text)) }
    }
}
