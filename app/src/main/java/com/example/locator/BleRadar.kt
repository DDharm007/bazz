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
import com.example.deviceengine.OnePlusNordDeviceFilter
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
 * Live Bluetooth locator separating Connected GATT RSSI (`readRemoteRssi()`) from BLE Advertisement
 * scanning into isolated Kalman filters and maps.
 *
 * CRITICAL: Connected earbuds often emit BLE advertisements at 10–18 dB lower TX power than the active
 * connected Bluetooth GATT link. Keeping them strictly separated prevents 15 dB source-flip jumps
 * that would otherwise corrupt directional finding.
 */
class BleRadar(
    private val context: Context,
    private val onBatteryAdvDetected: (address: String, name: String?, fe2cData: ByteArray?, mfgData: Map<Int, ByteArray>) -> Unit = { _, _, _, _ -> }
) {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val gattFilters = mutableMapOf<String, RssiFilter>()
    private val gattReadings = linkedMapOf<String, RadarTargetReading>()

    private val bleFilters = mutableMapOf<String, RssiFilter>()
    private val bleReadings = linkedMapOf<String, RadarTargetReading>()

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
     * for the currently connected earphones using its own dedicated Kalman filter.
     */
    fun pushConnectedGattRssi(address: String, name: String, rssi: Int) {
        if (!OnePlusNordDeviceFilter.isOnePlusNordEarbuds(name)) return
        val now = System.currentTimeMillis()
        val key = address.uppercase()
        val filter = gattFilters.getOrPut(key) { RssiFilter(processNoiseQ = 0.85f, measurementNoiseR = 5.5f) }
        val filtered = filter.pushSample(rssi, now)
        val zone = ProximityEngine.classify(filtered.filteredRssi, filtered.trend, now, now)
        val distMeters = ProximityEngine.estimateDistanceMeters(filtered.filteredRssi, txPowerAt1m = -52f)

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
            sourceLabel = SOURCE_GATT,
            lastSeenMs = now
        )
        gattReadings[key] = reading

        val sortedNearby = buildNearbyList(now)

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
            statusMessage = if (gattReadings.isEmpty() && bleReadings.isEmpty()) "Radar paused." else "Radar paused · Showing last signal."
        )
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(result: ScanResult) {
        val address = result.device?.address ?: return
        val key = address.uppercase()
        val rawName = runCatching { result.scanRecord?.deviceName ?: result.device?.name }.getOrNull()?.trim()
        val current = _state.value
        val matchesTrackedAddr = !current.trackedAddress.isNullOrBlank() &&
            current.trackedAddress.equals(address, ignoreCase = true)
        val matchesOnePlusNord = OnePlusNordDeviceFilter.isOnePlusNordEarbuds(rawName)

        // Strictly ignore ALL other household Bluetooth appliances (TVs, speakers, watches, phones, etc.)!
        if (!matchesOnePlusNord && !matchesTrackedAddr) return

        val name = rawName?.takeIf { it.isNotBlank() } ?: current.trackedName ?: "OnePlus Nord Buds"
        val now = System.currentTimeMillis()
        val filter = bleFilters.getOrPut(key) { RssiFilter(processNoiseQ = 0.75f, measurementNoiseR = 6.2f) }
        val filtered = filter.pushSample(result.rssi, now)
        val zone = ProximityEngine.classify(filtered.filteredRssi, filtered.trend, now, now)
        val distMeters = ProximityEngine.estimateDistanceMeters(filtered.filteredRssi, txPowerAt1m = -59f)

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
            sourceLabel = SOURCE_BLE_ADV,
            lastSeenMs = now
        )
        bleReadings[key] = reading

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

        val active = resolveActiveReading(current.trackedAddress, current.trackedName)
        val sortedNearby = buildNearbyList(now)

        _state.value = current.copy(
            activeReading = active,
            nearbyBeacons = sortedNearby,
            statusMessage = active?.let { "${it.name} · ${it.filteredRssi.toInt()} dBm (${it.sourceLabel})" }
                ?: "Waiting for OnePlus Nord earbuds signal…"
        )
    }

    private fun buildNearbyList(now: Long): List<RadarTargetReading> {
        val merged = linkedMapOf<String, RadarTargetReading>()
        bleReadings.forEach { (k, v) ->
            if (now - v.lastSeenMs < 25_000L && OnePlusNordDeviceFilter.isOnePlusNordEarbuds(v.name)) {
                merged[k] = v
            }
        }
        gattReadings.forEach { (k, v) ->
            if (now - v.lastSeenMs < 25_000L && OnePlusNordDeviceFilter.isOnePlusNordEarbuds(v.name)) {
                merged[k] = v
            }
        }
        return merged.values.sortedByDescending { it.filteredRssi }.take(5)
    }

    private fun resolveActiveReading(trackedAddress: String?, trackedName: String?): RadarTargetReading? {
        val now = System.currentTimeMillis()
        // 1. ALWAYS prefer a fresh Connected GATT reading for OnePlus Nord first!
        if (!trackedAddress.isNullOrBlank()) {
            val gattExact = gattReadings[trackedAddress.uppercase()]
            if (gattExact != null && (now - gattExact.lastSeenMs) <= GATT_PRIORITY_WINDOW_MS) {
                return gattExact
            }
        }
        val anyFreshGatt = gattReadings.values
            .filter { (now - it.lastSeenMs) <= GATT_PRIORITY_WINDOW_MS }
            .firstOrNull { OnePlusNordDeviceFilter.isOnePlusNordEarbuds(it.name) }
        if (anyFreshGatt != null) return anyFreshGatt

        // 2. Fallback to BLE Advertisements strictly for OnePlus Nord only (NEVER other appliances!)
        if (!trackedAddress.isNullOrBlank()) {
            val bleExact = bleReadings[trackedAddress.uppercase()]
            if (bleExact != null && (now - bleExact.lastSeenMs) <= ProximityEngine.SIGNAL_TIMEOUT_MS) {
                return bleExact
            }
        }
        val nordBleMatch = bleReadings.values
            .filter { (now - it.lastSeenMs) <= ProximityEngine.SIGNAL_TIMEOUT_MS }
            .filter { OnePlusNordDeviceFilter.isOnePlusNordEarbuds(it.name) }
            .maxByOrNull { it.filteredRssi }
        if (nordBleMatch != null) return nordBleMatch

        // 3. Preserve most recent tracked OnePlus Nord reading even if aging out (never switch to another appliance)
        if (!trackedAddress.isNullOrBlank()) {
            gattReadings[trackedAddress.uppercase()]?.let { return it }
            bleReadings[trackedAddress.uppercase()]?.let { return it }
        }
        return null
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

    companion object {
        const val SOURCE_GATT = "Live Bluetooth Link"
        const val SOURCE_BLE_ADV = "BLE Advertisement"
        private const val GATT_PRIORITY_WINDOW_MS = 3_000L
    }
}
