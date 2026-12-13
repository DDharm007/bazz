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
    val isCaseBeacon: Boolean = false,
    val lastSeenMs: Long
)

data class BleRadarState(
    val isScanning: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val hasScanPermission: Boolean = false,
    val trackedAddress: String? = null,
    val trackedName: String? = null,
    val targetMode: FinderTargetMode = FinderTargetMode.ALL,
    val activeReading: RadarTargetReading? = null,
    val primaryBudReading: RadarTargetReading? = null,
    val secondaryBudReading: RadarTargetReading? = null,
    val caseReading: RadarTargetReading? = null,
    val nearbyBeacons: List<RadarTargetReading> = emptyList(),
    val statusMessage: String = "Tap Start Finder to monitor your OnePlus Nord earbuds."
)

/**
 * Strict OnePlus Nord Bluetooth locator separating:
 * 1) Connected Earbud GATT RSSI (`primaryBudReading`) — NEVER overwritten by the Charging Case!
 * 2) Distinct Secondary Earbud BLE RSSI (`secondaryBudReading`) — when dual-radio / LE Audio emits a 2nd MAC.
 * 3) Charging Case BLE Fast Pair (`0xFE2C`) / Case advertisement (`caseReading`).
 *
 * Completely ignores all non-OnePlus-Nord household appliances (TVs, speakers, watches, phones, etc.).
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

    fun setTargetMode(mode: FinderTargetMode) {
        val current = _state.value
        val resolved = resolveComponentReadings(current.trackedAddress, mode)
        _state.value = current.copy(
            targetMode = mode,
            activeReading = resolved.active,
            primaryBudReading = resolved.primaryBud,
            secondaryBudReading = resolved.secondaryBud,
            caseReading = resolved.caseBeacon
        )
    }

    fun setTrackedDevice(address: String?, name: String? = null) {
        val current = _state.value
        val resolvedName = name ?: current.trackedName
        val resolved = resolveComponentReadings(address, current.targetMode)
        _state.value = current.copy(
            trackedAddress = address,
            trackedName = resolvedName,
            activeReading = resolved.active,
            primaryBudReading = resolved.primaryBud,
            secondaryBudReading = resolved.secondaryBud,
            caseReading = resolved.caseBeacon
        )
    }

    /**
     * Ingests a real hardware RSSI reading from [android.bluetooth.BluetoothGatt.readRemoteRssi]
     * for the currently connected OnePlus Nord earbuds (Earbud radio — NEVER the case!).
     */
    fun pushConnectedGattRssi(address: String, name: String, rssi: Int) {
        if (!OnePlusNordDeviceFilter.isOnePlusNordEarbuds(name)) return
        val now = System.currentTimeMillis()
        val key = address.uppercase()
        val filter = gattFilters.getOrPut(key) { RssiFilter(processNoiseQ = 0.42f, measurementNoiseR = 7.0f) }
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
            isCaseBeacon = false,
            lastSeenMs = now
        )
        gattReadings[key] = reading

        val current = _state.value
        val resolved = resolveComponentReadings(address, current.targetMode)
        val sortedNearby = buildNearbyList(now)

        _state.value = current.copy(
            bluetoothEnabled = true,
            trackedAddress = address,
            trackedName = name,
            activeReading = resolved.active,
            primaryBudReading = resolved.primaryBud,
            secondaryBudReading = resolved.secondaryBud,
            caseReading = resolved.caseBeacon,
            nearbyBeacons = sortedNearby,
            statusMessage = resolved.active?.let { "${it.name} · ${it.filteredRssi.toInt()} dBm (${it.sourceLabel})" }
                ?: "$name · ${reading.filteredRssi.toInt()} dBm (Earbuds)"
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
                statusMessage = "Bluetooth scan permission is required to locate your OnePlus Nord earbuds."
            )
            return
        }
        if (!btOn) {
            _state.value = _state.value.copy(
                isScanning = false,
                hasScanPermission = true,
                bluetoothEnabled = false,
                statusMessage = "Bluetooth is turned off. Enable Bluetooth to locate your OnePlus Nord earbuds."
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
            val resolved = resolveComponentReadings(targetAddress, _state.value.targetMode)
            _state.value = _state.value.copy(
                isScanning = true,
                hasScanPermission = true,
                bluetoothEnabled = true,
                trackedAddress = targetAddress,
                trackedName = targetName,
                activeReading = resolved.active,
                primaryBudReading = resolved.primaryBud,
                secondaryBudReading = resolved.secondaryBud,
                caseReading = resolved.caseBeacon,
                statusMessage = "Listening for OnePlus Nord earbuds & case…"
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

        // Inspect Google Fast Pair 0xFE2C service data & manufacturer data
        val record = result.scanRecord
        val fe2c = record?.getServiceData(ParcelUuid(OnePlusProtocol.FAST_PAIR_SERVICE_UUID))
        val mfgMap = mutableMapOf<Int, ByteArray>()
        if (record != null) {
            val sparse = record.manufacturerSpecificData
            for (i in 0 until sparse.size()) {
                mfgMap[sparse.keyAt(i)] = sparse.valueAt(i)
            }
        }
        val parsedFastPair = OnePlusProtocol.parseFastPairBattery(fe2c)
        val hasCaseTelemetry = fe2c != null && (parsedFastPair?.caseBattery != null || parsedFastPair?.lidOpen != null)

        // Strictly ignore ALL other household Bluetooth appliances (TVs, speakers, watches, phones, etc.)!
        if (!matchesOnePlusNord && !matchesTrackedAddr) return

        val name = rawName?.takeIf { it.isNotBlank() } ?: current.trackedName ?: "OnePlus Nord Buds"
        val now = System.currentTimeMillis()
        val filter = bleFilters.getOrPut(key) { RssiFilter(processNoiseQ = 0.40f, measurementNoiseR = 7.2f) }
        val filtered = filter.pushSample(result.rssi, now)
        val zone = ProximityEngine.classify(filtered.filteredRssi, filtered.trend, now, now)
        val distMeters = ProximityEngine.estimateDistanceMeters(filtered.filteredRssi, txPowerAt1m = -59f)

        // Classify whether this BLE advertisement comes from the Charging Case vs an Earbud:
        // On OnePlus Nord Buds, Fast Pair 0xFE2C case frames or a separate RPA MAC while GATT is connected
        // identify the Charging Case advertisement cleanly!
        val hasActiveGatt = gattReadings.values.any { (now - it.lastSeenMs) <= GATT_PRIORITY_WINDOW_MS }
        val isDifferentFromGattMac = !current.trackedAddress.isNullOrBlank() &&
            !current.trackedAddress.equals(address, ignoreCase = true)
        val isCaseBeacon = hasCaseTelemetry || (fe2c != null) || (hasActiveGatt && isDifferentFromGattMac)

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
            sourceLabel = if (isCaseBeacon) SOURCE_CASE_BLE else SOURCE_BLE_ADV,
            isCaseBeacon = isCaseBeacon,
            lastSeenMs = now
        )
        bleReadings[key] = reading

        if (fe2c != null || mfgMap.isNotEmpty()) {
            onBatteryAdvDetected(address, name, fe2c, mfgMap)
        }

        val resolved = resolveComponentReadings(current.trackedAddress, current.targetMode)
        val sortedNearby = buildNearbyList(now)

        _state.value = current.copy(
            activeReading = resolved.active,
            primaryBudReading = resolved.primaryBud,
            secondaryBudReading = resolved.secondaryBud,
            caseReading = resolved.caseBeacon,
            nearbyBeacons = sortedNearby,
            statusMessage = resolved.active?.let { "${it.name} · ${it.filteredRssi.toInt()} dBm (${it.sourceLabel})" }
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

    private data class ResolvedComponents(
        val active: RadarTargetReading?,
        val primaryBud: RadarTargetReading?,
        val secondaryBud: RadarTargetReading?,
        val caseBeacon: RadarTargetReading?
    )

    private fun resolveComponentReadings(
        trackedAddress: String?,
        mode: FinderTargetMode
    ): ResolvedComponents {
        val now = System.currentTimeMillis()

        // 1. Primary Earbud: connected GATT link (guaranteed earbud radio, never the case!)
        val freshGatt = trackedAddress?.uppercase()?.let { gattReadings[it] }
            ?.takeIf { (now - it.lastSeenMs) <= GATT_PRIORITY_WINDOW_MS }
            ?: gattReadings.values
                .filter { (now - it.lastSeenMs) <= GATT_PRIORITY_WINDOW_MS }
                .firstOrNull { OnePlusNordDeviceFilter.isOnePlusNordEarbuds(it.name) }

        val freshBleNord = bleReadings.values
            .filter { (now - it.lastSeenMs) <= ProximityEngine.SIGNAL_TIMEOUT_MS }
            .filter { OnePlusNordDeviceFilter.isOnePlusNordEarbuds(it.name) }

        // 2. Charging Case: BLE advertisements flagged as Case / Fast Pair 0xFE2C
        val freshCase = freshBleNord
            .filter { it.isCaseBeacon }
            .maxByOrNull { it.filteredRssi }

        // 3. Non-case Earbud BLE advertisements (e.g. if earbuds aren't GATT-connected yet or emit 2 distinct bud MACs)
        val nonCaseBleBuds = freshBleNord
            .filter { !it.isCaseBeacon }
            .sortedByDescending { it.filteredRssi }

        val primaryBud = freshGatt ?: nonCaseBleBuds.firstOrNull()
        val secondaryBud = nonCaseBleBuds.firstOrNull { cand ->
            primaryBud != null && !cand.address.equals(primaryBud.address, ignoreCase = true)
        }

        val active: RadarTargetReading? = when (mode) {
            FinderTargetMode.CHARGING_CASE -> freshCase
            FinderTargetMode.BUDS_ONLY,
            FinderTargetMode.LEFT_BUD -> primaryBud
            FinderTargetMode.RIGHT_BUD -> secondaryBud ?: primaryBud
            FinderTargetMode.ALL -> primaryBud ?: freshCase
        }

        return ResolvedComponents(
            active = active,
            primaryBud = primaryBud,
            secondaryBud = secondaryBud,
            caseBeacon = freshCase
        )
    }

    fun checkSignalTimeout(nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        val active = current.activeReading
        if (active != null &&
            nowMs - active.lastSeenMs > ProximityEngine.SIGNAL_TIMEOUT_MS &&
            active.zone != ProximityZone.SIGNAL_LOST
        ) {
            _state.value = current.copy(
                activeReading = active.copy(zone = ProximityZone.SIGNAL_LOST)
            )
        }
    }

    companion object {
        const val SOURCE_GATT = "Live Bluetooth Link"
        const val SOURCE_BLE_ADV = "Earbud BLE"
        const val SOURCE_CASE_BLE = "Case BLE Beacon"
        private const val GATT_PRIORITY_WINDOW_MS = 3_000L
    }
}
