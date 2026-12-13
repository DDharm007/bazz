package com.example.deviceengine

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.example.core.permissions.PermissionManager
import com.example.integrations.oneplus.OnePlusAdapter
import com.example.integrations.oppo.OppoAdapter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiscoveryUiState(
    val isScanning: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val hasPermissions: Boolean = false,
    val pairedDevices: List<DiscoveredDevice> = emptyList(),
    val nearbyDevices: List<DiscoveredDevice> = emptyList(),
    val statusNote: String = "Tap Scan to discover nearby OnePlus, OPPO, and Bluetooth audio devices."
)

class DeviceDiscovery(
    private val context: Context,
    private val adapters: List<DeviceIntegrationAdapter> = listOf(OnePlusAdapter(), OppoAdapter())
) {
    private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val btAdapter: BluetoothAdapter? get() = btManager?.adapter

    private val _state = MutableStateFlow(DiscoveryUiState())
    val state: StateFlow<DiscoveryUiState> = _state.asStateFlow()

    private val discoveredMap = linkedMapOf<String, DiscoveredDevice>()
    private var scanCallback: ScanCallback? = null

    fun classifyModel(name: String?, address: String?): SupportedDeviceModel {
        for (adapter in adapters) {
            if (adapter.matchesDevice(name, address)) return adapter.model
        }
        return SupportedDeviceModel.GENERIC_WIRELESS
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedDevices() {
        val adapter = btAdapter
        val hasConn = PermissionManager.hasBluetoothConnect(context)
        val enabled = adapter?.isEnabled == true
        if (!hasConn || !enabled) {
            _state.value = _state.value.copy(
                bluetoothEnabled = enabled,
                hasPermissions = hasConn,
                pairedDevices = emptyList(),
                statusNote = when {
                    !hasConn -> "Grant Bluetooth permissions to view paired earbuds."
                    !enabled -> "Bluetooth is off. Turn on Bluetooth to connect your earbuds."
                    else -> _state.value.statusNote
                }
            )
            return
        }

        val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        val mapped = bonded.map { dev ->
            val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Device" }
            val matched = classifyModel(name, dev.address)
            DiscoveredDevice(
                address = dev.address,
                name = name,
                manufacturer = matched.manufacturer,
                matchedModel = matched,
                isPaired = true,
                isConnected = isDeviceAclConnected(dev)
            )
        }.sortedWith(
            compareByDescending<DiscoveredDevice> { it.matchedModel != SupportedDeviceModel.GENERIC_WIRELESS }
                .thenByDescending { it.isConnected }
                .thenBy { it.name }
        )

        _state.value = _state.value.copy(
            bluetoothEnabled = true,
            hasPermissions = true,
            pairedDevices = mapped
        )
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        refreshPairedDevices()
        val adapter = btAdapter
        if (!PermissionManager.hasBluetoothScan(context) || adapter?.isEnabled != true) {
            _state.value = _state.value.copy(isScanning = false)
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusNote = "BLE scanning is unavailable on this device. Use Android Bluetooth settings to pair."
            )
            return
        }

        stopScan()
        discoveredMap.clear()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                recordScan(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { recordScan(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                _state.value = _state.value.copy(
                    isScanning = false,
                    statusNote = "Scan failed (code $errorCode). Ensure Bluetooth & Location services are active."
                )
            }
        }
        scanCallback = cb

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .build()

        runCatching {
            scanner.startScan(null, settings, cb)
            _state.value = _state.value.copy(
                isScanning = true,
                statusNote = "Scanning for nearby Bluetooth devices…"
            )
        }.onFailure {
            _state.value = _state.value.copy(
                isScanning = false,
                statusNote = "Unable to start BLE discovery: ${it.localizedMessage ?: "Check permissions"}"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val cb = scanCallback
        scanCallback = null
        if (cb != null && PermissionManager.hasBluetoothScan(context)) {
            runCatching { btAdapter?.bluetoothLeScanner?.stopScan(cb) }
        }
        _state.value = _state.value.copy(isScanning = false)
    }

    @SuppressLint("MissingPermission")
    fun initiatePairing(address: String): Boolean {
        if (!PermissionManager.hasBluetoothConnect(context)) return false
        val device = runCatching { btAdapter?.getRemoteDevice(address) }.getOrNull() ?: return false
        return runCatching { device.createBond() }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private fun recordScan(result: ScanResult) {
        val dev = result.device ?: return
        val name = runCatching { result.scanRecord?.deviceName ?: dev.name }.getOrNull()?.trim()
        if (name.isNullOrBlank()) return
        val matched = classifyModel(name, dev.address)
        discoveredMap[dev.address] = DiscoveredDevice(
            address = dev.address,
            name = name,
            manufacturer = matched.manufacturer,
            matchedModel = matched,
            isPaired = runCatching { dev.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false),
            isConnected = false,
            rssi = result.rssi,
            lastSeenMs = System.currentTimeMillis()
        )
        _state.value = _state.value.copy(
            nearbyDevices = discoveredMap.values
                .sortedWith(
                    compareByDescending<DiscoveredDevice> { it.matchedModel != SupportedDeviceModel.GENERIC_WIRELESS }
                        .thenByDescending { it.rssi ?: -120 }
                )
                .take(25)
        )
    }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }
}
