package de.wegweiser.core.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IndoorBikeDataCodecTest {
    @Test
    fun parsesOfficialSpeedCadencePowerLayout() {
        val bytes = IndoorBikeDataCodec.encode(speedKmh = 27.54, cadenceRpm = 91.5, powerWatts = 223)
        assertEquals("4400c20ab700df00", bytes.toHex())
        val parsed = IndoorBikeDataCodec.parse(bytes)!!
        assertEquals(27.54, parsed.speedKmh.value!!, 0.0001)
        assertEquals(91.5, parsed.cadenceRpm.value!!, 0.0001)
        assertEquals(223.0, parsed.powerWatts.value!!, 0.0001)
    }

    @Test
    fun parsesMoreDataWithoutInventingSpeed() {
        val bytes = byteArrayOf(0x45, 0x00, 0xb6.toByte(), 0x00, 0xe8.toByte(), 0x03)
        val parsed = IndoorBikeDataCodec.parse(bytes)!!
        assertNull(parsed.speedKmh.value)
        assertEquals(91.0, parsed.cadenceRpm.value!!, 0.0001)
        assertEquals(1000.0, parsed.powerWatts.value!!, 0.0001)
    }

    @Test
    fun rejectsTruncationAndTrailingGarbage() {
        val valid = IndoorBikeDataCodec.encode(20.0, 80.0, 150)
        for (size in 0 until valid.size) {
            assertNull(IndoorBikeDataCodec.parse(valid.copyOf(size)), "size=$size")
        }
        assertNull(IndoorBikeDataCodec.parse(valid + 0x00))
    }

    @Test
    fun parsesOptionalDistanceAndElapsedTime() {
        val bytes = byteArrayOf(
            0x54, 0x08,
            0xd0.toByte(), 0x07,
            0xa0.toByte(), 0x00,
            0x40, 0x42, 0x0f,
            0x96.toByte(), 0x00,
            0x3c, 0x00,
        )
        val parsed = IndoorBikeDataCodec.parse(bytes)!!
        assertEquals(20.0, parsed.speedKmh.value!!, 0.0001)
        assertEquals(80.0, parsed.cadenceRpm.value!!, 0.0001)
        assertEquals(150.0, parsed.powerWatts.value!!, 0.0001)
        assertTrue(parsed.powerWatts.source == "ftms:0x2ad2")
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
