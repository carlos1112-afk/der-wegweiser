package de.wegweiser.app.ui

import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Einheitliche Anzeige von Messwerten. Fehlende Werte bleiben „unbekannt“, nie 0 oder geschätzt. */
object Format {
    const val UNKNOWN = "unbekannt"

    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY)
    private val thisYear = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY)
    private val otherYear = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY)

    /** Auf einen Blick lesbar: unter 50 m genau, bis 1 km auf 10 m gerundet, danach in km. */
    fun distance(meters: Double?): String {
        if (meters == null || !meters.isFinite() || meters < 0.0) return UNKNOWN
        if (meters < 50.0) return "${meters.roundToInt()} m"
        val tens = (meters / 10.0).roundToInt() * 10
        if (tens < 1000) return "$tens m"
        val km = meters / 1000.0
        return if (km < 99.95) String.format(Locale.GERMANY, "%.1f km", km) else "${km.roundToInt()} km"
    }

    fun duration(seconds: Double?): String {
        if (seconds == null || !seconds.isFinite() || seconds < 0.0) return UNKNOWN
        val minutes = (seconds / 60.0).roundToLong()
        return when {
            minutes < 1 -> "unter 1 min"
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0L -> "${minutes / 60} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }

    /** Geschätzte Werte werden als solche gekennzeichnet. */
    fun metric(metric: MetricV1, format: (Double?) -> String): String = when (metric.quality) {
        MetricQuality.UNKNOWN -> UNKNOWN
        MetricQuality.ESTIMATED -> "ca. " + format(metric.value)
        MetricQuality.KNOWN -> format(metric.value)
    }

    /** Einheiten ausgeschrieben, denn „m“ und „h“ liest TalkBack sonst als Buchstaben. */
    fun spoken(value: String): String {
        val words = value.split(' ')
        return words.mapIndexed { i, word ->
            when (word) {
                "m" -> "Meter"
                "km" -> "Kilometer"
                "h" -> if (words.getOrNull(i - 1) == "1") "Stunde" else "Stunden"
                "min" -> if (words.getOrNull(i - 1) == "1") "Minute" else "Minuten"
                "ca." -> "circa"
                else -> word
            }
        }.joinToString(" ")
    }

    fun time(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        clock.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    fun day(epochMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val day = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return when {
            day == today -> "Heute"
            day == today.minusDays(1) -> "Gestern"
            day.year == today.year -> thisYear.format(day)
            else -> otherYear.format(day)
        }
    }
}
