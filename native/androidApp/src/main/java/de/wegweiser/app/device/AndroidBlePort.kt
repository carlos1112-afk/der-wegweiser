package de.wegweiser.app.device

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import de.wegweiser.core.device.BikeMetrics
import de.wegweiser.core.device.BleDeviceKind
import de.wegweiser.core.device.BlePort
import de.wegweiser.core.device.BleScanResult
import de.wegweiser.core.device.CloseablePort
import de.wegweiser.core.device.IndoorBikeDataCodec
import de.wegweiser.core.geo.MetricValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.resume

/**
 * BLE scan + real GATT read of FTMS Indoor Bike Data (0x2AD2) and Battery Level (0x2A19).
 * Missing characteristics stay unknown — no invented watts/cadence/battery.
 */
class AndroidBlePort(private val context: Context) : BlePort {

    private val bluetoothManager: BluetoothManager?
        get() = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    @SuppressLint("MissingPermission")
    override fun scan(callback: (BleScanResult) -> Unit): CloseablePort {
        if (!hasBlePermissions(context)) return CloseablePort { }
        val adapter = bluetoothManager?.adapter
        val scanner = adapter?.bluetoothLeScanner ?: return CloseablePort { }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                val name = try { device.name } catch (_: SecurityException) { null }
                callback(
                    BleScanResult(
                        address = device.address,
                        name = name,
                        kind = classify(name, result.scanRecord?.serviceUuids?.map { it.toString() }),
                        rssi = result.rssi,
                    ),
                )
            }
        }
        scanner.startScan(null, settings, scanCallback)
        return CloseablePort { try { scanner.stopScan(scanCallback) } catch (_: Exception) { } }
    }

    @SuppressLint("MissingPermission")
    override suspend fun readSupportedMetrics(address: String): BikeMetrics? = withContext(Dispatchers.Main) {
        if (!hasBlePermissions(context)) return@withContext null
        val adapter = bluetoothManager?.adapter ?: return@withContext null
        val device = try { adapter.getRemoteDevice(address) } catch (_: Exception) { return@withContext null }
        suspendCancellableCoroutine { cont ->
            // A2: Batterie als MetricValue — fehlende/fehlgeschlagene Batterie = unknown, nie -1 (Crash).
            var batteryMetric: MetricValue? = null
            var measurement: IndoorBikeDataCodec.Measurement? = null
            var finished = false
            val handler = Handler(Looper.getMainLooper())
            lateinit var gatt: BluetoothGatt
            val dataUuid = UUID.fromString(IndoorBikeDataCodec.DATA_UUID)
            val batteryUuid = UUID.fromString(BATTERY_LEVEL_UUID)
            fun finish(result: BikeMetrics?) {
                if (finished) return
                finished = true
                handler.removeCallbacksAndMessages(null)
                try { gatt.close() } catch (_: Exception) { }
                if (cont.isActive) cont.resume(result)
            }
            fun maybeFinish() {
                val b = batteryMetric ?: return
                val m = measurement ?: return
                finish(BikeMetrics.fromFtms(m, b))
            }
            fun handleRead(c: BluetoothGattCharacteristic, value: ByteArray?, status: Int) {
                if (c.uuid != batteryUuid) return
                batteryMetric = if (status == BluetoothGatt.GATT_SUCCESS && value != null && value.isNotEmpty()) {
                    MetricValue.known((value[0].toInt() and 0xff).toDouble(), "%", "ble:0x2a19")
                } else {
                    MetricValue.unknown("%", "ble")
                }
                maybeFinish()
            }
            fun handleChange(c: BluetoothGattCharacteristic, value: ByteArray?) {
                if (c.uuid != dataUuid) return
                val bytes = value ?: return
                measurement = IndoorBikeDataCodec.parse(bytes)
                maybeFinish()
            }
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                    if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                        g.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finish(null)
                    }
                }
                override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) { finish(null); return }
                    val ftms = g.getService(UUID.fromString(IndoorBikeDataCodec.SERVICE_UUID))
                    val data = ftms?.getCharacteristic(dataUuid)
                    if (data != null) {
                        g.setCharacteristicNotification(data, true)
                        val cccd = data.getDescriptor(UUID.fromString(CCCD_UUID))
                        if (cccd != null) {
                            @Suppress("DEPRECATION")
                            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            g.writeDescriptor(cccd)
                        }
                    }
                    val batteryChar = g.getService(UUID.fromString(BATTERY_SERVICE_UUID))
                        ?.getCharacteristic(batteryUuid)
                    if (batteryChar != null) {
                        @Suppress("DEPRECATION")
                        g.readCharacteristic(batteryChar)
                    } else {
                        batteryMetric = MetricValue.unknown("%", "ble")
                        maybeFinish()
                    }
                }
                // A3: beide Overloads — deprecated (API < 33) und neu (API 33+), gemeinsame Logik.
                @Deprecated("Deprecated in Java")
                override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                    @Suppress("DEPRECATION")
                    handleRead(c, c.value, status)
                }
                @RequiresApi(Build.VERSION_CODES.TIRAMISU)
                override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                    handleRead(c, value, status)
                }
                @Deprecated("Deprecated in Java")
                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                    @Suppress("DEPRECATION")
                    handleChange(c, c.value)
                }
                @RequiresApi(Build.VERSION_CODES.TIRAMISU)
                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                    handleChange(c, value)
                }
            }
            handler.postDelayed({ finish(null) }, 25_000)
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            cont.invokeOnCancellation { try { gatt.disconnect(); gatt.close() } catch (_: Exception) { } }
        }
    }

    private fun classify(name: String?, serviceUuids: List<String>?): BleDeviceKind {
        val n = name?.lowercase() ?: ""
        val services = serviceUuids?.joinToString(",").orEmpty().lowercase()
        return when {
            services.contains("1826") || n.contains("kickr") || n.contains("tacx") ||
                n.contains("wahoo") || n.contains("elite") || n.contains("trainer") -> BleDeviceKind.bike_motor
            services.contains("cyclingpower") || n.contains("power") -> BleDeviceKind.speed_sensor
            services.contains("heartrate") || n.contains("hr") -> BleDeviceKind.heart_rate
            services.contains("cadence") -> BleDeviceKind.cadence
            n.contains("bosch") || n.contains("bafang") || n.contains("shimano") ||
                n.contains("mahle") || n.contains("specialized") || n.contains("lev") ||
                n.contains("duo") -> BleDeviceKind.bike_motor
            else -> BleDeviceKind.unknown
        }
    }

    companion object {
        const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"
        const val BATTERY_SERVICE_UUID = "0000180f-0000-1000-8000-00805f9b34fb"
        const val BATTERY_LEVEL_UUID = "00002a19-0000-1000-8000-00805f9b34fb"

        fun hasBlePermissions(context: Context): Boolean {
            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            return perms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        }
    }
}
