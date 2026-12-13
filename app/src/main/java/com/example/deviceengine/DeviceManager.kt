package com.example.deviceengine

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.example.core.bluetooth.BluetoothEventBus
import com.example.core.bluetooth.BluetoothSystemEvent
import com.example.core.database.BazzPreferences
import com.example.core.database.SavedDeviceEntity
import com.example.core.database.TouchConfigEntity
import com.example.core.notifications.BazzMonitorService
import com.example.core.notifications.BazzNotificationHelper
import com.example.core.permissions.PermissionManager
import com.example.integrations.oneplus.OnePlusAdapter
import com.example.integrations.oneplus.OnePlusCapabilities
import com.example.integrations.oneplus.OnePlusProtocol
import com.example.integrations.oppo.OppoAdapter
import com.example.integrations.oppo.OppoProtocol
import com.example.locator.LastKnownLocationProvider
import com.example.visualization.DeviceVisualState
import com.example.visualization.TelemetrySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Universal Device Engine orchestrating real Bluetooth A2DP/HFP/GATT state, manufacturer adapters
 * (OnePlus Nord Buds 3R & OPPO Enco Air5), honest capability enforcement, battery telemetry,
 * last-known phone GPS capture, and local Room activity logging.
 */
class DeviceManager(
    private val context: Context,
    private val repository: DeviceRepository,
    private val preferences: BazzPreferences,
    private val locationProvider: LastKnownLocationProvider,
    private val scope: CoroutineScope
) {
    private val onePlusAdapter = OnePlusAdapter()
    private val oppoAdapter = OppoAdapter()
    private val adapters: List<DeviceIntegrationAdapter> = listOf(onePlusAdapter, oppoAdapter)

    private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val btAdapter: BluetoothAdapter? get() = btManager?.adapter

    private var activeGatt: BluetoothGatt? = null
    private var vendorWriteCharacteristic: BluetoothGattCharacteristic? = null

    private val genericCapabilities = DeviceCapabilities(
        model = SupportedDeviceModel.GENERIC_WIRELESS,
        driverSpec = "Standard Bluetooth Audio Profile (A2DP / HFP)",
        supportsAnc = false,
        supportsTransparency = false,
        supportsAdaptiveAnc = false,
        supportsAncIntensity = false,
        supportsHardwareDspEq = false,
        supportsAndroidAppEq = true,
        supportsBassEnhancement = true,
        supportsSpatialAudio = true,
        supportsIndividualEarbudRing = false,
        supportsCaseBatteryViaBleAdv = false,
        supportsTouchCustomization = false,
        supportedGestures = emptyList(),
        supportedTouchActions = emptyList(),
        manufacturerAudioPresets = emptyList(),
        protocolNotes = "Standard Bluetooth audio device. Supports live Android HFP/GATT battery reporting where exposed, Android AudioFX EQ, BLE Radar, and phone-recorded last-known location."
    )

    private val _session = MutableStateFlow(
        ActiveDeviceSession(
            deviceName = SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R.displayName,
            manufacturer = SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R.manufacturer,
            model = SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R,
            capabilities = OnePlusCapabilities.nordBuds3R,
            connectionStatus = ConnectionStatus.DISCONNECTED,
            visualState = DeviceVisualState.CASE_OPEN,
            telemetrySource = TelemetrySource.INTERACTIVE_PREVIEW
        )
    )
    val session: StateFlow<ActiveDeviceSession> = _session.asStateFlow()

    init {
        observeBluetoothEvents()
        refreshConnectedAudioDevices()
    }

    fun capabilitiesFor(model: SupportedDeviceModel): DeviceCapabilities = when (model) {
        SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R -> onePlusAdapter.capabilities
        SupportedDeviceModel.OPPO_ENCO_AIR5 -> oppoAdapter.capabilities
        SupportedDeviceModel.GENERIC_WIRELESS -> genericCapabilities
    }

    fun adapterFor(model: SupportedDeviceModel): DeviceIntegrationAdapter? = when (model) {
        SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R -> onePlusAdapter
        SupportedDeviceModel.OPPO_ENCO_AIR5 -> oppoAdapter
        SupportedDeviceModel.GENERIC_WIRELESS -> null
    }

    /**
     * Switches the interactive 3D showcase model (OnePlus Nord Buds 3R or OPPO Enco Air5)
     * when inspecting hardware states prior to or without a live physical pairing.
     * Clearly marks telemetry as INTERACTIVE_PREVIEW and never fabricates live battery percentages.
     */
    fun selectPreviewModel(model: SupportedDeviceModel) {
        val current = _session.value
        if (current.connectionStatus == ConnectionStatus.CONNECTED) return
        val caps = capabilitiesFor(model)
        _session.value = current.copy(
            address = null,
            deviceName = model.displayName,
            manufacturer = model.manufacturer,
            model = model,
            capabilities = caps,
            battery = DeviceBatterySnapshot(sourceNote = "Connect ${model.displayName} via Bluetooth to read real battery"),
            visualState = DeviceVisualState.CASE_OPEN,
            telemetrySource = TelemetrySource.INTERACTIVE_PREVIEW,
            activeAncMode = AncMode.OFF,
            ancStatusNote = null
        )
    }

    /**
     * Allows user-triggered 3D inspection of any animation state while preserving honest source labeling.
     */
    fun setPreviewVisualState(state: DeviceVisualState) {
        val current = _session.value
        val source = if (current.connectionStatus == ConnectionStatus.CONNECTED) {
            TelemetrySource.ESTIMATED_STATE
        } else {
            TelemetrySource.INTERACTIVE_PREVIEW
        }
        _session.value = current.copy(
            visualState = state,
            telemetrySource = source
        )
    }

    @SuppressLint("MissingPermission")
    fun refreshConnectedAudioDevices() {
        val adapter = btAdapter
        if (adapter == null || !adapter.isEnabled) {
            _session.value = _session.value.copy(
                connectionStatus = ConnectionStatus.BLUETOOTH_OFF,
                visualState = DeviceVisualState.DISCONNECTED
            )
            return
        }
        if (!PermissionManager.hasBluetoothConnect(context)) return

        val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        val connectedDevice = bonded.firstOrNull { isDeviceAclConnected(it) }
        if (connectedDevice != null) {
            attachLiveDevice(connectedDevice)
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToDeviceAddress(address: String, displayName: String? = null) {
        val adapter = btAdapter ?: return
        if (!PermissionManager.hasBluetoothConnect(context)) return
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return
        val resolvedName = displayName ?: runCatching { device.name }.getOrNull() ?: "Bluetooth Audio"
        val model = detectModel(resolvedName, address)
        _session.value = _session.value.copy(
            address = address,
            deviceName = resolvedName,
            manufacturer = model.manufacturer,
            model = model,
            capabilities = capabilitiesFor(model),
            connectionStatus = ConnectionStatus.CONNECTING
        )
        attachLiveDevice(device)
    }

    @SuppressLint("MissingPermission")
    private fun attachLiveDevice(device: BluetoothDevice) {
        val address = device.address
        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Wireless Audio"
        val model = detectModel(name, address)
        val caps = capabilitiesFor(model)
        val hfpBattery = readHfpBatteryLevel(device)
        val now = System.currentTimeMillis()

        val batterySnapshot = if (hfpBattery != null) {
            DeviceBatterySnapshot(
                combinedHfpPercent = hfpBattery,
                lastUpdatedMs = now,
                sourceNote = "Verified via Android Bluetooth HFP ($hfpBattery%)"
            )
        } else {
            DeviceBatterySnapshot(
                sourceNote = "Connected · Waiting for GATT or BLE Fast Pair battery reading"
            )
        }

        val visual = when {
            hfpBattery != null && hfpBattery <= 20 -> DeviceVisualState.LOW_BATTERY
            hfpBattery != null && hfpBattery >= 99 -> DeviceVisualState.FULLY_CHARGED
            else -> DeviceVisualState.BOTH_REMOVED
        }

        _session.value = ActiveDeviceSession(
            address = address,
            deviceName = name,
            manufacturer = model.manufacturer,
            model = model,
            capabilities = caps,
            connectionStatus = ConnectionStatus.CONNECTED,
            battery = batterySnapshot,
            visualState = visual,
            telemetrySource = if (hfpBattery != null) TelemetrySource.HARDWARE_VERIFIED else TelemetrySource.ESTIMATED_STATE
        )

        connectGatt(device)

        scope.launch {
            val loc = locationProvider.captureCurrentPhoneLocation()
            val existing = repository.getSavedDevice(address)
            repository.upsertDevice(
                SavedDeviceEntity(
                    address = address,
                    name = name,
                    manufacturer = model.manufacturer,
                    modelType = model.id,
                    firmwareVersion = existing?.firmwareVersion,
                    lastConnectedAt = now,
                    lastLeftBattery = existing?.lastLeftBattery,
                    lastRightBattery = existing?.lastRightBattery,
                    lastCaseBattery = existing?.lastCaseBattery,
                    lastLatitude = loc?.latitude ?: existing?.lastLatitude,
                    lastLongitude = loc?.longitude ?: existing?.lastLongitude,
                    lastLocationAccuracyMeters = loc?.accuracyMeters ?: existing?.lastLocationAccuracyMeters,
                    lastLocationTimestamp = loc?.timestampMs ?: existing?.lastLocationTimestamp
                )
            )
            repository.logActivity(
                deviceAddress = address,
                deviceName = name,
                eventType = "CONNECTED",
                title = "Connected to $name",
                detail = hfpBattery?.let { "Live HFP battery: $it%" } ?: "Active Bluetooth link established"
            )
            if (hfpBattery != null && hfpBattery <= 20) {
                val settings = preferences.settingsFlow.first()
                if (settings.notificationsEnabled) {
                    BazzNotificationHelper.notifyLowBattery(context, name, hfpBattery)
                }
            }
            val settings = preferences.settingsFlow.first()
            if (settings.backgroundMonitoringEnabled) {
                BazzMonitorService.start(context, "Connected · $name")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectGatt(device: BluetoothDevice) {
        if (!PermissionManager.hasBluetoothConnect(context)) return
        runCatching { activeGatt?.close() }
        vendorWriteCharacteristic = null

        activeGatt = runCatching {
            device.connectGatt(context, false, object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        runCatching { gatt.discoverServices() }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        vendorWriteCharacteristic = null
                        _session.value = _session.value.copy(gattVendorChannelAvailable = false)
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) return

                    // Check standard Battery Service 0x180F -> 0x2A19
                    val batteryChar = gatt.getService(OnePlusProtocol.BATTERY_SERVICE_UUID)
                        ?.getCharacteristic(OnePlusProtocol.BATTERY_LEVEL_CHAR_UUID)
                    if (batteryChar != null) {
                        runCatching { gatt.readCharacteristic(batteryChar) }
                    }

                    // Check standard Device Info Service 0x180A -> Firmware 0x2A26
                    val fwChar = gatt.getService(OnePlusProtocol.DEVICE_INFO_SERVICE_UUID)
                        ?.getCharacteristic(OnePlusProtocol.FIRMWARE_REV_CHAR_UUID)
                    if (fwChar != null && batteryChar == null) {
                        runCatching { gatt.readCharacteristic(fwChar) }
                    }

                    // Check vendor GATT control channel for OPPO / Oplus
                    val vendorChar = gatt.getService(OppoProtocol.VENDOR_CONTROL_SERVICE_UUID)
                        ?.getCharacteristic(OppoProtocol.VENDOR_CONTROL_WRITE_UUID)
                    vendorWriteCharacteristic = vendorChar
                    _session.value = _session.value.copy(gattVendorChannelAvailable = vendorChar != null)
                }

                @Deprecated("Deprecated in API 33")
                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    status: Int
                ) {
                    if (status != BluetoothGatt.GATT_SUCCESS) return
                    @Suppress("DEPRECATION")
                    val bytes = characteristic.value ?: return
                    handleGattRead(characteristic.uuid, bytes, gatt)
                }

                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                    status: Int
                ) {
                    if (status != BluetoothGatt.GATT_SUCCESS) return
                    handleGattRead(characteristic.uuid, value, gatt)
                }
            })
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun handleGattRead(uuid: java.util.UUID, value: ByteArray, gatt: BluetoothGatt) {
        when (uuid) {
            OnePlusProtocol.BATTERY_LEVEL_CHAR_UUID -> {
                val pct = value.firstOrNull()?.toInt()?.and(0xFF)?.takeIf { it in 0..100 }
                if (pct != null) {
                    val now = System.currentTimeMillis()
                    _session.value = _session.value.copy(
                        battery = _session.value.battery.copy(
                            combinedHfpPercent = pct,
                            lastUpdatedMs = now,
                            sourceNote = "Verified via BLE GATT Battery Service ($pct%)"
                        ),
                        telemetrySource = TelemetrySource.HARDWARE_VERIFIED
                    )
                }
                // Chain read firmware revision if present
                val fwChar = gatt.getService(OnePlusProtocol.DEVICE_INFO_SERVICE_UUID)
                    ?.getCharacteristic(OnePlusProtocol.FIRMWARE_REV_CHAR_UUID)
                if (fwChar != null) {
                    runCatching { gatt.readCharacteristic(fwChar) }
                }
            }
            OnePlusProtocol.FIRMWARE_REV_CHAR_UUID -> {
                val fw = value.decodeToString().trim().takeIf { it.isNotBlank() }
                if (fw != null) {
                    _session.value = _session.value.copy(firmwareVersion = fw)
                }
            }
        }
    }

    /**
     * Ingests real BLE Fast Pair (0xFE2C) & vendor advertisements captured by [com.example.locator.BleRadar].
     * Only updates fields actually present in the hardware advertisement packet.
     */
    fun onBleAdvertisementTelemetry(
        address: String,
        name: String?,
        fe2cData: ByteArray?,
        manufacturerData: Map<Int, ByteArray>
    ) {
        val current = _session.value
        val model = detectModel(name ?: current.deviceName, address)
        val adapter = adapterFor(model) ?: onePlusAdapter
        val parsed = adapter.parseAdvertisementBattery(fe2cData, manufacturerData) ?: return

        val now = System.currentTimeMillis()
        val updatedBattery = current.battery.copy(
            left = parsed.leftBattery?.let {
                BatteryComponentState(it, parsed.leftCharging, isHardwareVerified = true)
            } ?: current.battery.left,
            right = parsed.rightBattery?.let {
                BatteryComponentState(it, parsed.rightCharging, isHardwareVerified = true)
            } ?: current.battery.right,
            caseBattery = parsed.caseBattery?.let {
                BatteryComponentState(it, parsed.caseCharging, isHardwareVerified = true)
            } ?: current.battery.caseBattery,
            lastUpdatedMs = now,
            sourceNote = "Verified via BLE Fast Pair advertisement"
        )

        val derivedVisual = when {
            updatedBattery.anyLowBattery -> DeviceVisualState.LOW_BATTERY
            parsed.caseCharging == true -> DeviceVisualState.CASE_CHARGING
            parsed.leftCharging == true && parsed.rightCharging == true -> DeviceVisualState.BOTH_CHARGING
            parsed.leftCharging == true -> DeviceVisualState.LEFT_CHARGING
            parsed.rightCharging == true -> DeviceVisualState.RIGHT_CHARGING
            parsed.lidOpen == true -> DeviceVisualState.CASE_OPEN
            else -> current.visualState
        }

        _session.value = current.copy(
            battery = updatedBattery,
            visualState = derivedVisual,
            telemetrySource = TelemetrySource.HARDWARE_VERIFIED
        )
    }

    @SuppressLint("MissingPermission")
    fun applyAncMode(mode: AncMode, intensity: AncIntensity = _session.value.ancIntensity): HardwareCommandResult {
        val current = _session.value
        if (!current.capabilities.supportsAnc) {
            return HardwareCommandResult.UnsupportedByHardware("${current.deviceName} does not support ANC hardware.")
        }
        val packet = adapterFor(current.model)?.buildAncCommandPacket(mode, intensity)
        if (current.connectionStatus != ConnectionStatus.CONNECTED) {
            _session.value = current.copy(
                activeAncMode = mode,
                ancIntensity = intensity,
                ancStatusNote = "Connect ${current.deviceName} to send ANC commands."
            )
            return HardwareCommandResult.NotConnected
        }

        val char = vendorWriteCharacteristic
        val gatt = activeGatt
        if (char != null && gatt != null && packet != null && PermissionManager.hasBluetoothConnect(context)) {
            val wrote = runCatching {
                @Suppress("DEPRECATION")
                char.value = packet
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(char)
            }.getOrDefault(false)
            if (wrote) {
                _session.value = current.copy(
                    activeAncMode = mode,
                    ancIntensity = intensity,
                    ancStatusNote = "Sent ${mode.label} command to vendor GATT channel."
                )
                return HardwareCommandResult.Acknowledged("Sent ${mode.label} to ${current.deviceName}.")
            }
        }

        val reason = "Hardware GATT control characteristic unavailable on this firmware — ANC mode not confirmed by earbuds."
        _session.value = current.copy(ancStatusNote = reason)
        return HardwareCommandResult.UnsupportedByHardware(reason)
    }

    @SuppressLint("MissingPermission")
    fun saveAndApplyTouchMapping(
        isLeft: Boolean,
        gesture: TouchGesture,
        action: TouchAction,
        fullConfig: TouchConfigEntity
    ): HardwareCommandResult {
        val current = _session.value
        val packet = adapterFor(current.model)?.buildTouchConfigPacket(isLeft, gesture, action)
        var hardwareAck = false
        val result: HardwareCommandResult

        if (current.connectionStatus != ConnectionStatus.CONNECTED) {
            result = HardwareCommandResult.NotConnected
        } else if (vendorWriteCharacteristic != null && activeGatt != null && packet != null &&
            PermissionManager.hasBluetoothConnect(context)
        ) {
            val wrote = runCatching {
                @Suppress("DEPRECATION")
                vendorWriteCharacteristic!!.value = packet
                @Suppress("DEPRECATION")
                activeGatt!!.writeCharacteristic(vendorWriteCharacteristic!!)
            }.getOrDefault(false)
            hardwareAck = wrote
            result = if (wrote) {
                HardwareCommandResult.Acknowledged("Gesture command sent to ${current.deviceName}.")
            } else {
                HardwareCommandResult.Rejected("Earbuds rejected gesture write request.")
            }
        } else {
            result = HardwareCommandResult.UnsupportedByHardware(
                "Saved locally in BAZZ. Hardware write skipped: authenticated manufacturer GATT channel not exposed."
            )
        }

        scope.launch {
            repository.saveTouchConfig(fullConfig.copy(hardwareAcknowledged = hardwareAck))
            repository.logActivity(
                deviceAddress = current.address,
                deviceName = current.deviceName,
                eventType = "DEVICE_CHANGE",
                title = "Touch mapping updated",
                detail = "${if (isLeft) "Left" else "Right"} ${gesture.label} → ${action.label} (${if (hardwareAck) "Sent to GATT" else "Saved locally only"})"
            )
        }
        return result
    }

    private fun observeBluetoothEvents() {
        scope.launch {
            BluetoothEventBus.events.collect { event ->
                when (event) {
                    is BluetoothSystemEvent.AdapterStateChanged -> {
                        if (!event.enabled) {
                            _session.value = _session.value.copy(
                                connectionStatus = ConnectionStatus.BLUETOOTH_OFF,
                                visualState = DeviceVisualState.DISCONNECTED
                            )
                        } else {
                            refreshConnectedAudioDevices()
                        }
                    }
                    is BluetoothSystemEvent.AclConnected -> {
                        connectToDeviceAddress(event.address, event.name)
                    }
                    is BluetoothSystemEvent.AclDisconnected -> {
                        handleUnexpectedDisconnect(event.address, event.name)
                    }
                }
            }
        }
    }

    private fun handleUnexpectedDisconnect(address: String, name: String?) {
        val current = _session.value
        if (current.address != null && current.address != address) return

        val label = name ?: current.deviceName
        _session.value = current.copy(
            connectionStatus = ConnectionStatus.DISCONNECTED,
            visualState = DeviceVisualState.DISCONNECTED,
            gattVendorChannelAvailable = false
        )
        runCatching { activeGatt?.close() }
        activeGatt = null
        vendorWriteCharacteristic = null

        scope.launch {
            val loc = locationProvider.captureCurrentPhoneLocation()
            val existing = repository.getSavedDevice(address)
            val now = System.currentTimeMillis()
            if (existing != null) {
                repository.upsertDevice(
                    existing.copy(
                        lastLatitude = loc?.latitude ?: existing.lastLatitude,
                        lastLongitude = loc?.longitude ?: existing.lastLongitude,
                        lastLocationAccuracyMeters = loc?.accuracyMeters ?: existing.lastLocationAccuracyMeters,
                        lastLocationTimestamp = loc?.timestampMs ?: now
                    )
                )
            }
            val locationNote = if (loc != null) {
                "Phone location saved (${String.format("%.4f, %.4f", loc.latitude, loc.longitude)} ±${loc.accuracyMeters.toInt()}m)"
            } else {
                "Disconnected · Enable location permission to record last-known spot."
            }
            repository.logActivity(
                deviceAddress = address,
                deviceName = label,
                eventType = "DISCONNECTED",
                title = "$label disconnected",
                detail = locationNote
            )
            val settings = preferences.settingsFlow.first()
            if (settings.notificationsEnabled && settings.leftBehindAlertsEnabled) {
                BazzNotificationHelper.notifyLeftBehind(context, label, locationNote)
            }
            BazzMonitorService.stop(context)
        }
    }

    private fun detectModel(name: String?, address: String?): SupportedDeviceModel {
        for (adapter in adapters) {
            if (adapter.matchesDevice(name, address)) return adapter.model
        }
        return SupportedDeviceModel.GENERIC_WIRELESS
    }

    private fun readHfpBatteryLevel(device: BluetoothDevice): Int? {
        return runCatching {
            val method = device.javaClass.getMethod("getBatteryLevel")
            val value = method.invoke(device) as? Int ?: -1
            value.takeIf { it in 0..100 }
        }.getOrNull()
    }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    fun release() {
        runCatching { activeGatt?.close() }
        activeGatt = null
    }
}
