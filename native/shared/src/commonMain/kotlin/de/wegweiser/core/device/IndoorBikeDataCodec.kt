package de.wegweiser.core.device

import de.wegweiser.core.geo.MetricValue

/** FTMS 1.0, Indoor Bike Data characteristic 0x2AD2. All multi-byte integers are little-endian. */
object IndoorBikeDataCodec {
    const val SERVICE_UUID = "00001826-0000-1000-8000-00805f9b34fb"
    const val DATA_UUID = "00002ad2-0000-1000-8000-00805f9b34fb"
    const val CONTROL_POINT_UUID = "00002ad9-0000-1000-8000-00805f9b34fb"

    data class Measurement(
        val speedKmh: MetricValue,
        val cadenceRpm: MetricValue,
        val powerWatts: MetricValue,
    )

    fun parse(bytes: ByteArray): Measurement? {
        if (bytes.size < 2) return null
        val reader = Reader(bytes)
        val flags = reader.u16() ?: return null
        val speed = if (flags and 0x0001 == 0) {
            reader.u16()?.let { known(it / 100.0, "km/h") } ?: return null
        } else unknown("km/h")
        if (flags and 0x0002 != 0 && reader.u16() == null) return null
        val cadence = if (flags and 0x0004 != 0) {
            reader.u16()?.let { known(it / 2.0, "rpm") } ?: return null
        } else unknown("rpm")
        if (flags and 0x0008 != 0 && reader.u16() == null) return null
        if (flags and 0x0010 != 0 && reader.skip(3) == null) return null
        if (flags and 0x0020 != 0 && reader.s16() == null) return null
        val power = if (flags and 0x0040 != 0) {
            reader.s16()?.let { known(it.toDouble(), "W") } ?: return null
        } else unknown("W")
        if (flags and 0x0080 != 0 && reader.s16() == null) return null
        if (flags and 0x0100 != 0 && reader.skip(5) == null) return null
        if (flags and 0x0200 != 0 && reader.skip(1) == null) return null
        if (flags and 0x0400 != 0 && reader.skip(1) == null) return null
        if (flags and 0x0800 != 0 && reader.u16() == null) return null
        if (flags and 0x1000 != 0 && reader.u16() == null) return null
        if (reader.remaining != 0) return null
        return Measurement(speed, cadence, power)
    }

    fun encode(speedKmh: Double, cadenceRpm: Double, powerWatts: Int): ByteArray {
        require(speedKmh >= 0 && speedKmh <= 655.35)
        require(cadenceRpm >= 0 && cadenceRpm <= 32767.5)
        require(powerWatts in -32768..32767)
        val speed = (speedKmh * 100).toInt()
        val cadence = (cadenceRpm * 2).toInt()
        return byteArrayOf(
            0x44, 0x00,
            (speed and 0xff).toByte(), ((speed ushr 8) and 0xff).toByte(),
            (cadence and 0xff).toByte(), ((cadence ushr 8) and 0xff).toByte(),
            (powerWatts and 0xff).toByte(), ((powerWatts ushr 8) and 0xff).toByte(),
        )
    }

    private fun known(value: Double, unit: String) = MetricValue.known(value, unit, "ftms:0x2ad2")
    private fun unknown(unit: String) = MetricValue.unknown(unit, "ftms:0x2ad2")

    private class Reader(private val bytes: ByteArray) {
        var offset = 0
            private set
        val remaining: Int get() = bytes.size - offset

        fun skip(count: Int): Unit? = if (remaining >= count) {
            offset += count
            Unit
        } else null

        fun u16(): Int? {
            if (remaining < 2) return null
            val value = (bytes[offset].toInt() and 0xff) or
                ((bytes[offset + 1].toInt() and 0xff) shl 8)
            offset += 2
            return value
        }

        fun s16(): Int? = u16()?.let { if (it >= 0x8000) it - 0x10000 else it }
    }
}
