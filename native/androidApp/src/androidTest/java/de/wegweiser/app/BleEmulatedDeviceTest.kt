package de.wegweiser.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.wegweiser.app.device.AndroidBlePort
import de.wegweiser.core.device.BleScanResult
import de.wegweiser.core.device.IndoorBikeDataCodec
import de.wegweiser.core.geo.MetricQuality
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs against the gRPC-emulated FTMS trainer (tools/emulation/kickr_ftms_device.py).
 * Verifies scan classification, real GATT metric read, and control-point permission behavior.
 */
@RunWith(AndroidJUnit4::class)
class BleEmulatedDeviceTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun findTrainer(timeoutMs: Long = 25_000): BleScanResult? {
        val port = AndroidBlePort(context)
        val latch = CountDownLatch(1)
        var found: BleScanResult? = null
        val handle = port.scan { r ->
            if ((r.name ?: "").contains("KICKR", ignoreCase = true) && found == null) {
                found = r
                latch.countDown()
            }
        }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        handle.close()
        return found
    }

    @Test
    fun scanAndReadRealMetrics() {
        val trainer = findTrainer()
        assertNotNull("emulated KICKR not found in scan", trainer)
        android.util.Log.i("WegweiserBle", "SCAN " + trainer!!.name + " " + trainer.address + " kind=" + trainer.kind)
        val metrics = runBlocking { AndroidBlePort(context).readSupportedMetrics(trainer.address) }
        assertNotNull("readSupportedMetrics returned null", metrics)
        android.util.Log.i("WegweiserBle", "METRICS battery=" + metrics!!.batteryPercent + " cadence=" + metrics.cadenceRpm + " speed=" + metrics.speedKmh)
        assertEquals(MetricQuality.known, metrics.batteryPercent.quality)
        assertEquals(87.0, metrics.batteryPercent.value!!, 0.001)
        assertEquals(MetricQuality.known, metrics.cadenceRpm.quality)
        assertEquals(MetricQuality.known, metrics.speedKmh.quality)
    }

    @SuppressLint("MissingPermission")
    @Test
    fun controlPointEnforcesRequestControl() {
        val trainer = findTrainer() ?: error("trainer not found")
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val device = adapter.getRemoteDevice(trainer.address)
        val responses = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()
        val connected = CountDownLatch(1)
        val servicesReady = CountDownLatch(1)
        val responseLatch = CountDownLatch(2)
        lateinit var gatt: BluetoothGatt
        val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) { connected.countDown(); g.discoverServices() }
            }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { servicesReady.countDown() }
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                if (c.uuid == UUID.fromString(IndoorBikeDataCodec.CONTROL_POINT_UUID)) {
                    @Suppress("DEPRECATION") responses.add(c.value)
                    responseLatch.countDown()
                }
            }
        }
        gatt = device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
        assertTrue("connect timeout", connected.await(15, TimeUnit.SECONDS))
        assertTrue("discover timeout", servicesReady.await(15, TimeUnit.SECONDS))
        val cp = gatt.getService(UUID.fromString(IndoorBikeDataCodec.SERVICE_UUID))
            .getCharacteristic(UUID.fromString(IndoorBikeDataCodec.CONTROL_POINT_UUID))
        gatt.setCharacteristicNotification(cp, true)
        val cccd = cp.getDescriptor(UUID.fromString(AndroidBlePort.CCCD_UUID))
        @Suppress("DEPRECATION") cccd.value = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        @Suppress("DEPRECATION") gatt.writeDescriptor(cccd)
        Thread.sleep(500)
        // set target power WITHOUT request control -> expect result 0x05 (control not permitted)
        @Suppress("DEPRECATION") cp.value = byteArrayOf(0x05, 0x96.toByte(), 0x00)
        @Suppress("DEPRECATION") cp.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        @Suppress("DEPRECATION") gatt.writeCharacteristic(cp)
        // then request control -> expect 0x80 0x00 0x01
        Thread.sleep(800)
        @Suppress("DEPRECATION") cp.value = byteArrayOf(0x00)
        @Suppress("DEPRECATION") gatt.writeCharacteristic(cp)
        assertTrue("control point responses timeout", responseLatch.await(15, TimeUnit.SECONDS))
        gatt.close()
        val list = responses.toList()
        android.util.Log.i("WegweiserBle", "CP_RESPONSES " + list.joinToString { it.joinToString("") { b -> "%02x".format(b) } })
        assertTrue("expected >=2 responses", list.size >= 2)
        val denied = list[0]
        assertEquals(0x80.toByte(), denied[0]); assertEquals(0x05.toByte(), denied[1]); assertEquals(0x05.toByte(), denied[2])
        val granted = list[1]
        assertEquals(0x80.toByte(), granted[0]); assertEquals(0x00.toByte(), granted[1]); assertEquals(0x01.toByte(), granted[2])
    }
}
