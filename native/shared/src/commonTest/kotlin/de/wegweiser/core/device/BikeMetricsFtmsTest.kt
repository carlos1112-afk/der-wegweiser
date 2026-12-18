package de.wegweiser.core.device

import de.wegweiser.core.geo.MetricQuality
import de.wegweiser.core.geo.MetricValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class BikeMetricsFtmsTest {
    @Test
    fun mapsKnownPowerCadenceSpeedFromFtms() {
        val frame = IndoorBikeDataCodec.encode(speedKmh = 27.54, cadenceRpm = 91.5, powerWatts = 223)
        val m = IndoorBikeDataCodec.parse(frame)!!
        val metrics = BikeMetrics.fromFtms(m, MetricValue.known(87.0, "%", "ble:0x2a19"))
        assertEquals(MetricQuality.known, metrics.powerWatts.quality)
        assertEquals(223.0, metrics.powerWatts.value!!, 0.001)
        assertEquals(91.5, metrics.cadenceRpm.value!!, 0.001)
        assertEquals(27.54, metrics.speedKmh.value!!, 0.001)
        assertEquals(87.0, metrics.batteryPercent.value!!, 0.001)
        assertEquals(MetricQuality.unknown, metrics.assistLevel.quality)
    }

    @Test
    fun absentPowerStaysUnknownNotZero() {
        // flags: cadence present, power absent, speed present
        val bytes = byteArrayOf(0x04, 0x00, 0xd0.toByte(), 0x07, 0xb6.toByte(), 0x00)
        val m = IndoorBikeDataCodec.parse(bytes)!!
        val metrics = BikeMetrics.fromFtms(m, MetricValue.unknown("%", "ble"))
        assertNull(metrics.powerWatts.value)
        assertEquals(MetricQuality.unknown, metrics.powerWatts.quality)
        assertEquals(91.0, metrics.cadenceRpm.value!!, 0.001)
    }

    @Test
    fun allUnknownHasUnknownPower() {
        assertEquals(MetricQuality.unknown, BikeMetrics.allUnknown.powerWatts.quality)
        assertNull(BikeMetrics.allUnknown.powerWatts.value)
    }

    // A2-Regression: Der fruehere -1-Sentinel haette die 0..100-Init verletzt (Crash).
    @Test
    fun negativeBatteryViolatesInvariant() {
        val m = IndoorBikeDataCodec.parse(IndoorBikeDataCodec.encode(speedKmh = 20.0, cadenceRpm = 80.0, powerWatts = 150))!!
        assertFailsWith<IllegalArgumentException> {
            BikeMetrics.fromFtms(m, MetricValue.known(-1.0, "%", "ble"))
        }
    }

    @Test
    fun unknownBatteryIsSafeAndCarriesNoValue() {
        val m = IndoorBikeDataCodec.parse(IndoorBikeDataCodec.encode(speedKmh = 20.0, cadenceRpm = 80.0, powerWatts = 150))!!
        val metrics = BikeMetrics.fromFtms(m, MetricValue.unknown("%", "ble"))
        assertEquals(MetricQuality.unknown, metrics.batteryPercent.quality)
        assertNull(metrics.batteryPercent.value)
        assertEquals(20.0, metrics.speedKmh.value!!, 0.001)
    }
}
