package com.example.locator

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.example.core.permissions.PermissionManager
import com.example.integrations.oneplus.OnePlusProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RadarTargetReading(
    val address: String,
    val name: String,
    val rawRssi: Int,
    val filteredRssi: Float,
    val stabilityPercent: Int,
    val trend: SignalTrend,
    val zone: ProximityZone,
    val history: List<Float>,
    val lastSeenMs: Long
)

data class BleRadarState(
    val isScanning: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val hasScanPermission: Boolean = false,
    val trackedAddress: String? = null,
    val activeReading: RadarTargetReading? = null,
    val nearbyBeacons: List<RadarTargetReading> = emptyList(),
    val statusMessage: String = "Tap Start Radar to monitor live BLE advertisements."
)

/**
 * Live BLE advertisement scanner feeding [RssiFilter] and [ProximityEngine].
 * Never fabricates RSSI readings when Bluetooth is off or no advertisements are received.
 */
class BleRadar(
    private val context: Context,
    private val onBatteryAdvDetected: (address: String, name: String?, fe2cData: ByteArray?, mfgData: Map<Int, ByteArray>) -> Unit = { _, _, _, _ -> }
) {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val filters = mutableMapOf<String, RssiFilter>()
    private val readings = linkedMapOf<String, RadarTargetReading>()

    private val _state = MutableStateFlow(BleRadarState())
    val state: StateFlow<BleRadarState> = _state.asStateFlow()

    private var scanCallback: ScanCallback? = null

    fun setTrackedDevice(address: String?) {
        _state.value = _state.value.copy(
            trackedAddress = address,
            activeReading = address?.let { readings[it] }
        )
    }

    @SuppressLint("MissingPermission")
    fun startScanning(targetAddress: String? = _state.value.trackedAddress) {
        val btAdapter = adapter
        val hasPerm = PermissionManager.hasBluetoothScan(context)
        val btOn = btAdapter?.isEnabled == true

        if (!hasPerm) {
            _state.value = _state.value.copy(
                isScanning = false,
                hasScanPermission = false,
                bluetoothEnabled = btOn,
                statusMessage = "Bluetooth scan permission is required to monitor BLE advertisements."
            )
            return
        }
        if (!btOn) {
            _state.value = _state.value.copy(
                isScanning = false,
                hasScanPermission = true,
                bluetoothEnabled = false,
                statusMessage = "Bluetooth is turned off. Enable Bluetooth to locate nearby earbuds."
            )
            return
        }

        stopScanning()

        val scanner = btAdapter.bluetoothLeScanner
        if (scanner == null) {
            _state.value = _state.value.copy(
                isScanning = false,
                hasScanPermission = true,
                bluetoothEnabled = true,
                statusMessage = "BLE hardware scanner is unavailable on this device."
            )
            return
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleScanResult(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                _state.value = _state.value.copy(
                    isScanning = false,
                    statusMessage = "BLE scan stopped (error code $errorCode)."
                )
            }
        }
        scanCallback = callback

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching {
            scanner.startScan(null, settings, callback)
            _state.value = _state.value.copy(
                isScanning = true,
                hasScanPermission = true,
                bluetoothEnabled = true,
                trackedAddress = targetAddress,
                statusMessage = "Listening for live BLE advertisements…"
            )
        }.onFailure {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Could not start BLE scan: ${it.localizedMessage ?: "Permission or hardware error"}"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        val cb = scanCallback
        scanCallback = null
        if (cb != null && PermissionManager.hasBluetoothScan(context)) {
            runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
        }
        _state.value = _state.value.copy(
            isScanning = false,
            statusMessage = if (readings.isEmpty()) "Radar paused." else "Radar paused · Showing last observed advertisements."
        )
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(result: ScanResult) {
        val address = result.device?.address ?: return
        val name = runCatching { result.scanRecord?.deviceName ?: result.device?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "BLE Audio ($address)"

        val now = System.currentTimeMillis()
        val filter = filters.getOrPut(address) { RssiFilter() }
        val filtered = filter.pushSample(result.rssi, now)
        val zone = ProximityEngine.classify(filtered.filteredRssi, filtered.trend, now, now)

        val reading = RadarTargetReading(
            address = address,
            name = name,
            rawRssi = filtered.rawRssi,
            filteredRssi = filtered.filteredRssi,
            stabilityPercent = filtered.stabilityPercent,
            trend = filtered.trend,
            zone = zone,
            history = filtered.history,
            lastSeenMs = now
        )
        readings[address] = reading

        // Inspect Google Fast Pair 0xFE2C service data & manufacturer data for battery frames
        val record = result.scanRecord
        if (record != null) {
            val fe2c = record.getServiceData(ParcelUuid(OnePlusProtocol.FAST_PAIR_SERVICE_UUID))
            val mfgMap = mutableMapOf<Int, ByteArray>()
            val sparse = record.manufacturerSpecificData
            for (i in 0 until sparse.size()) {
                mfgMap[sparse.keyAt(i)] = sparse.valueAt(i)
            }
            if (fe2c != null || mfgMap.isNotEmpty()) {
                onBatteryAdvDetected(address, name, fe2c, mfgMap)
            }
        }

        val tracked = _state.value.trackedAddress
        val active = when {
            tracked != null -> readings[tracked]
            else -> readings.values.maxByOrNull { it.filteredRssi }
        }
        val sortedNearby = readings.values
            .filter { now - it.lastSeenMs < 25_000L }
            .sortedByDescending { it.filteredRssi }
            .take(12)

        _state.value = _state.value.copy(
            activeReading = active,
            nearbyBeacons = sortedNearby,
            statusMessage = active?.let { "${it.name} · ${it.rawRssi} dBm" }
                ?: "Scanning nearby BLE signals…"
        )
    }

    fun checkSignalTimeout(nowMs: Long = System.currentTimeMillis()) {
        val active = _state.value.activeReading ?: return
        if (nowMs - active.lastSeenMs > ProximityEngine.SIGNAL_TIMEOUT_MS &&
            active.zone != ProximityZone.SIGNAL_LOST
        ) {
            _state.value = _state.value.copy(
                activeReading = active.copy(zone = ProximityZone.SIGNAL_LOST)
            )
        }
    }
}
