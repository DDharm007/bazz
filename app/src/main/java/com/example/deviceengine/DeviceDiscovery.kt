package com.example.deviceengine

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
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
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val btAdapter: BluetoothAdapter? get() = btManager?.adapter

    private val _state = MutableStateFlow(DiscoveryUiState())
    val state: StateFlow<DiscoveryUiState> = _state.asStateFlow()

    private val discoveredMap = linkedMapOf<String, DiscoveredDevice>()
    private var scanCallback: ScanCallback? = null

    private var externalConnectedAddresses: Set<String> = emptySet()

    fun updateConnectedAddresses(addresses: Set<String>) {
        externalConnectedAddresses = addresses
        refreshPairedDevices()
    }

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

        val activeAudioNamesAndAddrs = collectActiveAudioDeviceKeys()
        val gattConnectedAddrs = runCatching {
            btManager?.getConnectedDevices(BluetoothProfile.GATT)?.map { it.address.uppercase() }.orEmpty().toSet()
        }.getOrDefault(emptySet())

        val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        val mapped = bonded.map { dev ->
            val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Device" }
            val matched = classifyModel(name, dev.address)
            val addrUpper = dev.address.uppercase()
            val connected = addrUpper in externalConnectedAddresses ||
                addrUpper in gattConnectedAddrs ||
                addrUpper in activeAudioNamesAndAddrs.first ||
                name.lowercase() in activeAudioNamesAndAddrs.second ||
                isDeviceAclConnected(dev)
            DiscoveredDevice(
                address = dev.address,
                name = name,
                manufacturer = resolveManufacturerLabel(name, matched),
                matchedModel = matched,
                isPaired = true,
                isConnected = connected
            )
        }.sortedWith(
            compareByDescending<DiscoveredDevice> { it.isConnected }
                .thenByDescending { it.matchedModel != SupportedDeviceModel.GENERIC_WIRELESS }
                .thenByDescending { isAudioDeviceName(it.name) }
                .thenBy { it.name }
        )

        val connectedCount = mapped.count { it.isConnected }
        _state.value = _state.value.copy(
            bluetoothEnabled = true,
            hasPermissions = true,
            pairedDevices = mapped,
            statusNote = if (connectedCount > 0) {
                "$connectedCount Bluetooth device${if (connectedCount == 1) "" else "s"} currently connected."
            } else {
                "Select a paired earphone below or tap Scan Nearby to discover BLE devices."
            }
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
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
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
        val addrUpper = dev.address.uppercase()
        discoveredMap[dev.address] = DiscoveredDevice(
            address = dev.address,
            name = name,
            manufacturer = resolveManufacturerLabel(name, matched),
            matchedModel = matched,
            isPaired = runCatching { dev.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false),
            isConnected = addrUpper in externalConnectedAddresses,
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

    private fun collectActiveAudioDeviceKeys(): Pair<Set<String>, Set<String>> {
        val addrs = mutableSetOf<String>()
        val names = mutableSetOf<String>()
        val outputs = runCatching { audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
            ?: return Pair(addrs, names)

        for (info in outputs) {
            val isBt = info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
                    info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    ))
            if (!isBt) continue
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val addr = runCatching { info.address }.getOrNull()?.trim()
                if (!addr.isNullOrBlank() && addr.contains(":")) {
                    addrs.add(addr.uppercase())
                }
            }
            val prod = info.productName?.toString()?.trim()
            if (!prod.isNullOrBlank()) {
                names.add(prod.lowercase())
            }
        }
        return Pair(addrs, names)
    }

    private fun resolveManufacturerLabel(name: String, matched: SupportedDeviceModel): String {
        if (matched != SupportedDeviceModel.GENERIC_WIRELESS) return matched.manufacturer
        val low = name.lowercase()
        return when {
            low.contains("oneplus") -> "OnePlus"
            low.contains("oppo") || low.contains("enco") -> "OPPO"
            low.contains("airpods") || low.contains("beats") -> "Apple"
            low.contains("galaxy") || low.contains("samsung") -> "Samsung"
            low.contains("sony") || low.contains("wf-") || low.contains("wh-") -> "Sony"
            low.contains("boat") || low.contains("airdopes") || low.contains("rockerz") -> "boAt"
            low.contains("nothing") || low.contains("cmf") -> "Nothing"
            low.contains("realme") -> "realme"
            low.contains("jbl") -> "JBL"
            low.contains("bose") -> "Bose"
            low.contains("pixel buds") -> "Google"
            else -> "Bluetooth Audio"
        }
    }

    private fun isAudioDeviceName(name: String): Boolean {
        val low = name.lowercase()
        return listOf("buds", "pods", "enco", "ear", "head", "audio", "beat", "airdopes", "rockerz", "tws", "anc", "pro")
            .any { low.contains(it) }
    }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    companion object {
        @SuppressLint("MissingPermission")
        fun isLikelyAudioBluetoothDevice(device: BluetoothDevice): Boolean {
            val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
            return major == BluetoothClass.Device.Major.AUDIO_VIDEO || major == BluetoothClass.Device.Major.WEARABLE
        }
    }
}
