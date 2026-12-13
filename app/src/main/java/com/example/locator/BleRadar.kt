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
    val estimatedDistanceMeters: Float,
    val stabilityPercent: Int,
    val trend: SignalTrend,
    val zone: ProximityZone,
    val history: List<Float>,
    val sourceLabel: String = "BLE Beacon",
    val lastSeenMs: Long
)

data class BleRadarState(
    val isScanning: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val hasScanPermission: Boolean = false,
    val trackedAddress: String? = null,
    val trackedName: String? = null,
    val activeReading: RadarTargetReading? = null,
    val nearbyBeacons: List<RadarTargetReading> = emptyList(),
    val statusMessage: String = "Tap Start Finder to monitor live Bluetooth signal."
)

/**
 * Live Bluetooth locator fusing BOTH:
 * 1) Real-time connected BluetoothGatt RSSI (`readRemoteRssi()`) for actively connected earbuds, AND
 * 2) Low-latency BLE advertisement scanning with smart MAC + device-name matching (handles rotating BLE RPA MACs).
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

    fun setTrackedDevice(address: String?, name: String? = null) {
        val current = _state.value
        val resolvedName = name ?: current.trackedName
        val resolvedActive = resolveActiveReading(address, resolvedName)
        _state.value = current.copy(
            trackedAddress = address,
            trackedName = resolvedName,
            activeReading = resolvedActive
        )
    }

    /**
     * Ingests a real hardware RSSI reading from [android.bluetooth.BluetoothGatt.readRemoteRssi]
     * for the currently connected earphones — essential because connected earbuds often stop
     * emitting BLE scan advertisements.
     */
    fun pushConnectedGattRssi(address: String, name: String, rssi: Int) {
        val now = System.currentTimeMillis()
        val key = address.uppercase()
        val filter = filters.getOrPut(key) { RssiFilter(processNoiseQ = 0.95f, measurementNoiseR = 5.5f) }
        val filtered = filter.pushSample(rssi, now)
        val zone = ProximityEngine.classify(filtered.filteredRssi, filtered.trend, now, now)
        val distMeters = ProximityEngine.estimateDistanceMeters(filtered.filteredRssi)

        val reading = RadarTargetReading(
            address = address,
            name = name,
            rawRssi = filtered.rawRssi,
            filteredRssi = filtered.filteredRssi,
            estimatedDistanceMeters = distMeters,
            stabilityPercent = filtered.stabilityPercent,
            trend = filtered.trend,
            zone = zone,
            history = filtered.history,
            sourceLabel = "Live Bluetooth Link",
            lastSeenMs = now
        )
        readings[key] = reading

        val sortedNearby = readings.values
            .filter { now - it.lastSeenMs < 25_000L }
            .sortedByDescending { it.filteredRssi }
            .take(12)

        _state.value = _state.value.copy(
            bluetoothEnabled = true,
            trackedAddress = address,
            trackedName = name,
            activeReading = reading,
            nearbyBeacons = sortedNearby,
            statusMessage = "$name · ${reading.filteredRssi.toInt()} dBm (Live Bluetooth)"
        )
    }

    @SuppressLint("MissingPermission")
    fun startScanning(
        targetAddress: String? = _state.value.trackedAddress,
        targetName: String? = _state.value.trackedName
    ) {
        val btAdapter = adapter
        val hasPerm = PermissionManager.hasBluetoothScan(context)
        val btOn = btAdapter?.isEnabled == true

        _state.value = _state.value.copy(
            trackedAddress = targetAddress,
            trackedName = targetName
        )

        if (!hasPerm) {
            _state.value = _state.value.copy(
                isScanning = false,
                hasScanPermission = false,
                bluetoothEnabled = btOn,
                statusMessage = "Bluetooth scan permission is required to locate nearby earbuds."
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
                statusMessage = "Using connected Bluetooth link RSSI (BLE scanner unavailable)."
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
                    statusMessage = "BLE scan stopped (code $errorCode). Ensure Location & Bluetooth are on."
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
                trackedName = targetName,
                activeReading = resolveActiveReading(targetAddress, targetName),
                statusMessage = "Listening for live Bluetooth signal…"
            )
        }.onFailure {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Could not start BLE scan: ${it.localizedMessage ?: "Check permissions & GPS"}"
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
            statusMessage = if (readings.isEmpty()) "Radar paused." else "Radar paused · Showing last signal."
        )
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(result: ScanResult) {
        val address = result.device?.address ?: return
        val key = address.uppercase()
        val name = runCatching { result.scanRecord?.deviceName ?: result.device?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "BLE Device (${address.takeLast(5)})"

        val now = System.currentTimeMillis()
        val filter = filters.getOrPut(key) { RssiFilter() }
        val filtered = filter.pushSample(result.rssi, now)
        val zone = ProximityEngine.classify(filtered.filteredRssi, filtered.trend, now, now)
        val distMeters = ProximityEngine.estimateDistanceMeters(filtered.filteredRssi)

        val reading = RadarTargetReading(
            address = address,
            name = name,
            rawRssi = filtered.rawRssi,
            filteredRssi = filtered.filteredRssi,
            estimatedDistanceMeters = distMeters,
            stabilityPercent = filtered.stabilityPercent,
            trend = filtered.trend,
            zone = zone,
            history = filtered.history,
            sourceLabel = "BLE Advertisement",
            lastSeenMs = now
        )
        readings[key] = reading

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

        val current = _state.value
        val active = resolveActiveReading(current.trackedAddress, current.trackedName)
        val sortedNearby = readings.values
            .filter { now - it.lastSeenMs < 25_000L }
            .sortedByDescending { it.filteredRssi }
            .take(12)

        _state.value = current.copy(
            activeReading = active,
            nearbyBeacons = sortedNearby,
            statusMessage = active?.let { "${it.name} · ${it.filteredRssi.toInt()} dBm (${it.sourceLabel})" }
                ?: "Scanning nearby Bluetooth signals…"
        )
    }

    private fun resolveActiveReading(trackedAddress: String?, trackedName: String?): RadarTargetReading? {
        val now = System.currentTimeMillis()
        // 1. Exact MAC match (works for GATT RSSI and static BLE addresses)
        if (!trackedAddress.isNullOrBlank()) {
            val exact = readings[trackedAddress.uppercase()]
            if (exact != null && (now - exact.lastSeenMs) <= ProximityEngine.SIGNAL_TIMEOUT_MS) {
                return exact
            }
        }
        // 2. Smart name match (handles rotating BLE RPA MAC addresses on OnePlus/OPPO/AirPods/etc.)
        if (!trackedName.isNullOrBlank()) {
            val targetLow = trackedName.trim().lowercase()
            val nameMatch = readings.values
                .filter { (now - it.lastSeenMs) <= ProximityEngine.SIGNAL_TIMEOUT_MS }
                .filter { r ->
                    val rLow = r.name.trim().lowercase()
                    rLow == targetLow || rLow.contains(targetLow) || targetLow.contains(rLow)
                }
                .maxByOrNull { it.filteredRssi }
            if (nameMatch != null) return nameMatch
        }
        // 3. Preserve recent exact reading even if slightly stale, or strongest nearby beacon if nothing tracked
        if (!trackedAddress.isNullOrBlank()) {
            readings[trackedAddress.uppercase()]?.let { return it }
        }
        return readings.values
            .filter { (now - it.lastSeenMs) <= ProximityEngine.SIGNAL_TIMEOUT_MS }
            .maxByOrNull { it.filteredRssi }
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
