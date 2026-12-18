package de.wegweiser.core.device

import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricQuality
import de.wegweiser.core.geo.MetricValue
import kotlinx.serialization.Serializable

/**
 * Native device ports. commonMain defines contracts; Android adapters implement.
 * Nothing here invents sensor values — missing data stays unknown.
 */

interface LocationUpdatesPort {
    fun requestUpdates(callback: (LocationFix) -> Unit): CloseablePort
}

fun interface CloseablePort {
    fun close()
}

@Serializable
data class LocationFix(
    val point: GeoPoint,
    val accuracyMeters: MetricValue,
    val timestampEpochMs: Long,
    val source: String,
)

@Serializable
enum class BleDeviceKind {
    bike_motor,
    speed_sensor,
    heart_rate,
    cadence,
    unknown,
}

@Serializable
data class BleScanResult(
    val address: String,
    val name: String?,
    val kind: BleDeviceKind,
    val rssi: Int?,
)

interface BlePort {
    fun scan(callback: (BleScanResult) -> Unit): CloseablePort
    /** Returns null until a real characteristic is read — no placeholder watts/cadence. */
    suspend fun readSupportedMetrics(address: String): BikeMetrics?
}

@Serializable
data class BikeMetrics(
    val batteryPercent: MetricValue,
    val assistLevel: MetricValue,
    val cadenceRpm: MetricValue,
    val speedKmh: MetricValue,
    val powerWatts: MetricValue = MetricValue.unknown("W", "ble"),
) {
    init {
        // Battery must be known from device or unknown — never a guessed 80 %.
        if (batteryPercent.quality == MetricQuality.known) {
            require(batteryPercent.value != null && batteryPercent.value in 0.0..100.0) {
                "battery percent out of range"
            }
        }
    }

    companion object {
        val allUnknown = BikeMetrics(
            batteryPercent = MetricValue.unknown("%", "ble"),
            assistLevel = MetricValue.unknown("level", "ble"),
            cadenceRpm = MetricValue.unknown("rpm", "ble"),
            speedKmh = MetricValue.unknown("km/h", "ble"),
            powerWatts = MetricValue.unknown("W", "ble"),
        )

        /** Maps a parsed FTMS Indoor Bike Data frame + battery into BikeMetrics. Unknown stays unknown. */
        fun fromFtms(m: IndoorBikeDataCodec.Measurement, batteryPercent: MetricValue): BikeMetrics =
            BikeMetrics(
                batteryPercent = batteryPercent,
                assistLevel = MetricValue.unknown("level", "ble"),
                cadenceRpm = m.cadenceRpm,
                speedKmh = m.speedKmh,
                powerWatts = m.powerWatts,
            )
    }
}

interface SpeechPort {
    /** Uses system TTS. Returns false if engine unavailable — UI shows text instead. */
    suspend fun speak(text: String, queue: Boolean = false): Boolean

    /** One-shot recognition via system recognizer. Null = unavailable or no result. */
    suspend fun listenOnce(): SpeechResult?
}

@Serializable
sealed class SpeechResult {
    @Serializable
    data class Heard(val text: String, val confidence: Float?) : SpeechResult()

    @Serializable
    data class Unavailable(val reason: String) : SpeechResult()
}

/** Wake-word is a later module; this gate documents that honestly. */
object WakeWordGate {
    const val AVAILABLE = false
    const val REASON = "wake_word_not_implemented (openWakeWord/Porcupine later wave)"
}
