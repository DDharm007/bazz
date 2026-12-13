package com.example.deviceengine

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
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
 * Universal Device Engine orchestrating real Android Bluetooth A2DP, HFP, LE Audio, AudioManager,
 * and GATT connections, dynamic OS broadcast monitoring (including ACTION_BATTERY_LEVEL_CHANGED),
 * live GATT RSSI polling (`readRemoteRssi`), manufacturer adapters, and phone GPS capture.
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
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val btAdapter: BluetoothAdapter? get() = btManager?.adapter

    private var a2dpProxy: BluetoothProfile? = null
    private var headsetProxy: BluetoothProfile? = null
    private var leAudioProxy: BluetoothProfile? = null
    private var proxiesRequested = false

    private var activeGatt: BluetoothGatt? = null
    private var gattConnected: Boolean = false
    private var vendorWriteCharacteristic: BluetoothGattCharacteristic? = null

    /** Live RSSI callback fed directly into BleRadar / Precision Finder when GATT is connected. */
    var onLiveGattRssi: ((address: String, name: String, rssi: Int) -> Unit)? = null

    /** Notifies DeviceDiscovery whenever the set of truly connected addresses changes. */
    var onConnectedAddressesChanged: ((Set<String>) -> Unit)? = null

    private val genericCapabilities = DeviceCapabilities(
        model = SupportedDeviceModel.GENERIC_WIRELESS,
        driverSpec = "Standard Bluetooth Audio Profile (A2DP / HFP / BLE)",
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
        protocolNotes = "Standard Bluetooth audio device. Supports live Android A2DP/HFP/GATT connection tracking, OS battery reporting, Android AudioFX EQ, Precision Finder, and phone-recorded last-known GPS."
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

    private val dynamicBluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        handleBluetoothTurnedOff()
                    } else if (state == BluetoothAdapter.STATE_ON) {
                        ensureProfileProxies()
                        refreshConnectedAudioDevices()
                    }
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                    val device = extractBluetoothDevice(intent)
                    if (state == BluetoothProfile.STATE_CONNECTED && device != null && isAllowedTargetDevice(device)) {
                        attachLiveDevice(device, profileHint = profileLabelForAction(intent.action))
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                        // Re-check all profiles in case A2DP stayed connected while HFP dropped, or vice versa
                        refreshConnectedAudioDevices()
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractBluetoothDevice(intent)
                    if (device != null && isAllowedTargetDevice(device)) {
                        attachLiveDevice(device, profileHint = "Bluetooth Audio")
                    } else {
                        refreshConnectedAudioDevices()
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractBluetoothDevice(intent)
                    if (device != null && _session.value.address?.equals(device.address, ignoreCase = true) == true) {
                        handleUnexpectedDisconnect(device.address, runCatching { device.name }.getOrNull())
                    }
                    refreshConnectedAudioDevices()
                }
                ACTION_BATTERY_LEVEL_CHANGED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    if (!isAllowedTargetDevice(device)) return
                    val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                    if (level in 0..100) {
                        applyLiveOsBatteryUpdate(device, level)
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    refreshConnectedAudioDevices()
                }
            }
        }
    }

    init {
        registerDynamicReceiver()
        observeBluetoothEvents()
        ensureProfileProxies()
        refreshConnectedAudioDevices()
    }

    private fun registerDynamicReceiver() {
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(ACTION_BATTERY_LEVEL_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addAction(ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                dynamicBluetoothReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun ensureProfileProxies() {
        val adapter = btAdapter ?: return
        if (!adapter.isEnabled || !PermissionManager.hasBluetoothConnect(context)) return
        if (proxiesRequested && a2dpProxy != null && headsetProxy != null) return
        proxiesRequested = true

        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                when (profile) {
                    BluetoothProfile.A2DP -> a2dpProxy = proxy
                    BluetoothProfile.HEADSET -> headsetProxy = proxy
                    BluetoothProfile.LE_AUDIO -> leAudioProxy = proxy
                }
                refreshConnectedAudioDevices()
            }

            override fun onServiceDisconnected(profile: Int) {
                when (profile) {
                    BluetoothProfile.A2DP -> a2dpProxy = null
                    BluetoothProfile.HEADSET -> headsetProxy = null
                    BluetoothProfile.LE_AUDIO -> leAudioProxy = null
                }
            }
        }

        runCatching { adapter.getProfileProxy(context, listener, BluetoothProfile.A2DP) }
        runCatching { adapter.getProfileProxy(context, listener, BluetoothProfile.HEADSET) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { adapter.getProfileProxy(context, listener, BluetoothProfile.LE_AUDIO) }
        }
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
            activeProfileLabel = null,
            liveRssiDbm = null,
            battery = DeviceBatterySnapshot(sourceNote = "Connect ${model.displayName} via Bluetooth to read real battery"),
            visualState = DeviceVisualState.CASE_OPEN,
            telemetrySource = TelemetrySource.INTERACTIVE_PREVIEW,
            activeAncMode = AncMode.OFF,
            ancStatusNote = null
        )
    }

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

    /**
     * Queries all real public Android Bluetooth audio APIs (A2DP proxy, Headset/HFP proxy,
     * LE Audio proxy, AudioManager active BT outputs, GATT connected devices) to accurately reflect
     * the user's actual connected earphones right now.
     */
    @SuppressLint("MissingPermission")
    fun refreshConnectedAudioDevices() {
        val adapter = btAdapter
        if (adapter == null || !adapter.isEnabled) {
            handleBluetoothTurnedOff()
            return
        }
        if (!PermissionManager.hasBluetoothConnect(context)) return

        ensureProfileProxies()

        val connectedMap = linkedMapOf<String, Pair<BluetoothDevice, MutableSet<String>>>()

        fun record(dev: BluetoothDevice, profile: String) {
            if (!isAllowedTargetDevice(dev)) return
            val key = dev.address.uppercase()
            val entry = connectedMap.getOrPut(key) { dev to linkedSetOf() }
            entry.second.add(profile)
        }

        // 1. Official A2DP profile connected devices
        runCatching { a2dpProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
            .forEach { record(it, "A2DP") }

        // 2. Official Headset (HFP) profile connected devices
        runCatching { headsetProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
            .forEach { record(it, "HFP") }

        // 3. Official LE Audio profile connected devices (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { leAudioProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
                .forEach { record(it, "LE Audio") }
        }

        // 4. Official AudioManager active Bluetooth audio outputs (works reliably on Android 12–16!)
        val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        val bondedByAddr = bonded.associateBy { it.address.uppercase() }
        val bondedByName = bonded.associateBy { runCatching { it.name }.getOrNull()?.trim()?.lowercase().orEmpty() }

        val audioOutputs = runCatching { audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
        audioOutputs?.forEach { info ->
            val profileLabel = when {
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "A2DP"
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "HFP"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_BLE_HEADSET -> "LE Audio"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLE Audio"
                else -> null
            } ?: return@forEach

            var matchedDev: BluetoothDevice? = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val addr = runCatching { info.address }.getOrNull()?.trim()?.uppercase()
                if (!addr.isNullOrBlank() && addr.contains(":")) {
                    matchedDev = bondedByAddr[addr] ?: runCatching { adapter.getRemoteDevice(addr) }.getOrNull()
                }
            }
            if (matchedDev == null) {
                val prodName = info.productName?.toString()?.trim()?.lowercase()
                if (!prodName.isNullOrBlank()) {
                    matchedDev = bondedByName[prodName] ?: bonded.firstOrNull { dev ->
                        val dn = runCatching { dev.name }.getOrNull()?.trim()?.lowercase().orEmpty()
                        dn.isNotBlank() && (dn.contains(prodName) || prodName.contains(dn))
                    }
                }
            }
            if (matchedDev != null) {
                record(matchedDev, profileLabel)
            }
        }

        // 5. GATT connected audio devices
        runCatching { btManager?.getConnectedDevices(BluetoothProfile.GATT).orEmpty() }.getOrDefault(emptyList())
            .filter { isLikelyAudioOrSupported(it) }
            .forEach { record(it, "BLE GATT") }

        // 6. Reflection fallback for bonded audio devices
        if (connectedMap.isEmpty()) {
            bonded.filter { isDeviceAclConnected(it) && isLikelyAudioOrSupported(it) }
                .forEach { record(it, "Bluetooth Audio") }
        }

        onConnectedAddressesChanged?.invoke(connectedMap.keys.toSet())

        if (connectedMap.isEmpty()) {
            val current = _session.value
            if (current.connectionStatus == ConnectionStatus.CONNECTED ||
                current.connectionStatus == ConnectionStatus.BLUETOOTH_OFF
            ) {
                if (current.connectionStatus == ConnectionStatus.CONNECTED && current.address != null) {
                    handleUnexpectedDisconnect(current.address, current.deviceName)
                } else {
                    _session.value = current.copy(
                        connectionStatus = ConnectionStatus.DISCONNECTED,
                        activeProfileLabel = null,
                        liveRssiDbm = null,
                        visualState = DeviceVisualState.CASE_OPEN
                    )
                }
            }
            return
        }

        // Pick best connected audio device (prefer currently active address if still connected, else supported earbuds, else first A2DP/HFP)
        val currentAddr = _session.value.address?.uppercase()
        val chosen = connectedMap[currentAddr]
            ?: connectedMap.values.firstOrNull { (dev, _) ->
                detectModel(runCatching { dev.name }.getOrNull(), dev.address) != SupportedDeviceModel.GENERIC_WIRELESS
            }
            ?: connectedMap.values.first()

        val profileSummary = chosen.second.joinToString(" · ")
        attachLiveDevice(chosen.first, profileHint = profileSummary)
    }

    /**
     * Requests a real-time hardware RSSI reading from the connected BluetoothGatt link.
     * If the earphones are connected via A2DP/HFP but GATT disconnected, quietly re-attaches GATT
     * so live RSSI keeps streaming continuously.
     */
    @SuppressLint("MissingPermission")
    fun pollActiveGattRssi(): Boolean {
        if (!PermissionManager.hasBluetoothConnect(context)) return false
        val gatt = activeGatt
        if (gatt != null && gattConnected) {
            return runCatching { gatt.readRemoteRssi() }.getOrDefault(false)
        }
        val current = _session.value
        if (current.connectionStatus == ConnectionStatus.CONNECTED && !current.address.isNullOrBlank()) {
            val dev = runCatching { btAdapter?.getRemoteDevice(current.address) }.getOrNull()
            if (dev != null && activeGatt == null) {
                connectGatt(dev, autoConnect = false)
            }
        }
        return false
    }

    @SuppressLint("MissingPermission")
    fun connectToDeviceAddress(address: String, displayName: String? = null) {
        val adapter = btAdapter ?: return
        if (!PermissionManager.hasBluetoothConnect(context)) return
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: ""
        if (!OnePlusNordDeviceFilter.isOnePlusNordEarbuds(resolvedName)) return
        val model = detectModel(resolvedName, address)
        val manufacturer = resolveManufacturer(resolvedName, model)

        // Check if this device is ALREADY OS-connected on any audio profile
        val alreadyConnected = isAddressCurrentlyConnected(address, resolvedName)
        if (alreadyConnected) {
            attachLiveDevice(device, profileHint = "Bluetooth Audio")
            return
        }

        // Otherwise show honest CONNECTING state & attempt GATT link + A2DP profile reconnect
        _session.value = _session.value.copy(
            address = address,
            deviceName = resolvedName,
            manufacturer = manufacturer,
            model = model,
            capabilities = capabilitiesFor(model),
            connectionStatus = ConnectionStatus.CONNECTING,
            activeProfileLabel = "Connecting…",
            liveRssiDbm = null,
            battery = DeviceBatterySnapshot(sourceNote = "Connecting to $resolvedName…")
        )
        connectGatt(device, autoConnect = true)
    }

    @SuppressLint("MissingPermission")
    private fun isAddressCurrentlyConnected(address: String, name: String): Boolean {
        val upper = address.uppercase()
        val a2dpHit = runCatching { a2dpProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
            .any { it.address.equals(upper, ignoreCase = true) }
        val hfpHit = runCatching { headsetProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
            .any { it.address.equals(upper, ignoreCase = true) }
        val leHit = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { leAudioProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
                .any { it.address.equals(upper, ignoreCase = true) }
        } else false
        val audioHit = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { info ->
                val isBt = info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                if (!isBt) false
                else {
                    val addrMatch = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                        runCatching { info.address }.getOrNull()?.equals(upper, ignoreCase = true) == true
                    val nameMatch = info.productName?.toString()?.trim()?.equals(name.trim(), ignoreCase = true) == true
                    addrMatch || nameMatch
                }
            } ?: false
        }.getOrDefault(false)
        return a2dpHit || hfpHit || leHit || audioHit
    }

    @SuppressLint("MissingPermission")
    private fun attachLiveDevice(device: BluetoothDevice, profileHint: String? = null) {
        val address = device.address
        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Wireless Audio"
        val model = detectModel(name, address)
        val manufacturer = resolveManufacturer(name, model)
        val caps = capabilitiesFor(model)
        val hfpBattery = readHfpBatteryLevel(device)
        val now = System.currentTimeMillis()
        val current = _session.value
        val sameDeviceAlreadyConnected =
            current.address?.equals(address, ignoreCase = true) == true &&
                current.connectionStatus == ConnectionStatus.CONNECTED

        val batterySnapshot = when {
            hfpBattery != null -> {
                val base = if (sameDeviceAlreadyConnected) current.battery else DeviceBatterySnapshot()
                base.copy(
                    combinedHfpPercent = hfpBattery,
                    lastUpdatedMs = now,
                    sourceNote = "Verified via Android Bluetooth HFP ($hfpBattery%)"
                )
            }
            sameDeviceAlreadyConnected && current.battery.hasAnyReading -> current.battery
            else -> DeviceBatterySnapshot(
                sourceNote = "Connected · Reading Bluetooth GATT / HFP battery…"
            )
        }

        val effectivePct = batterySnapshot.combinedHfpPercent
            ?: batterySnapshot.left.percentage
            ?: batterySnapshot.right.percentage

        val visual = when {
            effectivePct != null && effectivePct <= 20 -> DeviceVisualState.LOW_BATTERY
            effectivePct != null && effectivePct >= 99 -> DeviceVisualState.FULLY_CHARGED
            else -> DeviceVisualState.BOTH_REMOVED
        }

        val resolvedProfile = profileHint ?: current.activeProfileLabel ?: "Bluetooth Audio"

        _session.value = ActiveDeviceSession(
            address = address,
            deviceName = name,
            manufacturer = manufacturer,
            model = model,
            capabilities = caps,
            connectionStatus = ConnectionStatus.CONNECTED,
            activeProfileLabel = resolvedProfile,
            liveRssiDbm = if (sameDeviceAlreadyConnected) current.liveRssiDbm else null,
            firmwareVersion = if (sameDeviceAlreadyConnected) current.firmwareVersion else null,
            battery = batterySnapshot,
            visualState = visual,
            telemetrySource = if (batterySnapshot.hasAnyReading) TelemetrySource.HARDWARE_VERIFIED else TelemetrySource.ESTIMATED_STATE,
            activeAncMode = if (sameDeviceAlreadyConnected) current.activeAncMode else AncMode.OFF,
            ancIntensity = if (sameDeviceAlreadyConnected) current.ancIntensity else AncIntensity.MODERATE,
            ancStatusNote = if (sameDeviceAlreadyConnected) current.ancStatusNote else null,
            gattVendorChannelAvailable = if (sameDeviceAlreadyConnected) current.gattVendorChannelAvailable else false
        )

        if (!sameDeviceAlreadyConnected || activeGatt == null || !gattConnected) {
            connectGatt(device, autoConnect = false)
        }

        if (!sameDeviceAlreadyConnected) {
            scope.launch {
                val loc = locationProvider.captureCurrentPhoneLocation()
                val existing = repository.getSavedDevice(address)
                repository.upsertDevice(
                    SavedDeviceEntity(
                        address = address,
                        name = name,
                        manufacturer = manufacturer,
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
                    detail = buildString {
                        append(resolvedProfile)
                        if (hfpBattery != null) append(" · Battery $hfpBattery%")
                    }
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
    }

    @SuppressLint("MissingPermission")
    private fun applyLiveOsBatteryUpdate(device: BluetoothDevice, level: Int) {
        val current = _session.value
        val matchesActive = current.address?.equals(device.address, ignoreCase = true) == true
        if (!matchesActive && current.connectionStatus != ConnectionStatus.CONNECTED) {
            attachLiveDevice(device, profileHint = "Bluetooth Audio")
        }
        if (_session.value.address?.equals(device.address, ignoreCase = true) == true) {
            val now = System.currentTimeMillis()
            _session.value = _session.value.copy(
                battery = _session.value.battery.copy(
                    combinedHfpPercent = level,
                    lastUpdatedMs = now,
                    sourceNote = "Verified via Android OS Bluetooth Battery ($level%)"
                ),
                telemetrySource = TelemetrySource.HARDWARE_VERIFIED
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectGatt(device: BluetoothDevice, autoConnect: Boolean) {
        if (!PermissionManager.hasBluetoothConnect(context)) return
        runCatching { activeGatt?.close() }
        gattConnected = false
        vendorWriteCharacteristic = null

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gattConnected = true
                    if (_session.value.address?.equals(gatt.device.address, ignoreCase = true) == true &&
                        _session.value.connectionStatus == ConnectionStatus.CONNECTING
                    ) {
                        _session.value = _session.value.copy(
                            connectionStatus = ConnectionStatus.CONNECTED,
                            activeProfileLabel = "BLE GATT"
                        )
                    }
                    runCatching { gatt.discoverServices() }
                    runCatching { gatt.readRemoteRssi() }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    gattConnected = false
                    vendorWriteCharacteristic = null
                    _session.value = _session.value.copy(
                        gattVendorChannelAvailable = false,
                        liveRssiDbm = null
                    )
                }
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) return
                val addr = gatt.device?.address ?: return
                val devName = runCatching { gatt.device?.name }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: _session.value.deviceName
                if (_session.value.address?.equals(addr, ignoreCase = true) == true) {
                    _session.value = _session.value.copy(liveRssiDbm = rssi)
                }
                onLiveGattRssi?.invoke(addr, devName, rssi)
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) return

                val batteryChar = gatt.getService(OnePlusProtocol.BATTERY_SERVICE_UUID)
                    ?.getCharacteristic(OnePlusProtocol.BATTERY_LEVEL_CHAR_UUID)
                if (batteryChar != null) {
                    runCatching { gatt.readCharacteristic(batteryChar) }
                }

                val fwChar = gatt.getService(OnePlusProtocol.DEVICE_INFO_SERVICE_UUID)
                    ?.getCharacteristic(OnePlusProtocol.FIRMWARE_REV_CHAR_UUID)
                if (fwChar != null && batteryChar == null) {
                    runCatching { gatt.readCharacteristic(fwChar) }
                }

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
        }

        activeGatt = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, autoConnect, callback)
            }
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

    fun onBleAdvertisementTelemetry(
        address: String,
        name: String?,
        fe2cData: ByteArray?,
        manufacturerData: Map<Int, ByteArray>
    ) {
        val current = _session.value
        val matchesActiveAddress = current.address?.equals(address, ignoreCase = true) == true
        if (!matchesActiveAddress && !OnePlusNordDeviceFilter.isOnePlusNordEarbuds(name)) return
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
                        if (!event.enabled) handleBluetoothTurnedOff()
                        else {
                            ensureProfileProxies()
                            refreshConnectedAudioDevices()
                        }
                    }
                    is BluetoothSystemEvent.AclConnected -> {
                        refreshConnectedAudioDevices()
                    }
                    is BluetoothSystemEvent.AclDisconnected -> {
                        handleUnexpectedDisconnect(event.address, event.name)
                    }
                }
            }
        }
    }

    private fun handleBluetoothTurnedOff() {
        gattConnected = false
        runCatching { activeGatt?.close() }
        activeGatt = null
        vendorWriteCharacteristic = null
        onConnectedAddressesChanged?.invoke(emptySet())
        _session.value = _session.value.copy(
            connectionStatus = ConnectionStatus.BLUETOOTH_OFF,
            activeProfileLabel = null,
            liveRssiDbm = null,
            visualState = DeviceVisualState.DISCONNECTED
        )
    }

    private fun handleUnexpectedDisconnect(address: String, name: String?) {
        val current = _session.value
        if (current.address != null && !current.address.equals(address, ignoreCase = true)) return

        val label = name ?: current.deviceName
        _session.value = current.copy(
            connectionStatus = ConnectionStatus.DISCONNECTED,
            activeProfileLabel = null,
            liveRssiDbm = null,
            visualState = DeviceVisualState.DISCONNECTED,
            gattVendorChannelAvailable = false
        )
        gattConnected = false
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

    private fun resolveManufacturer(name: String, model: SupportedDeviceModel): String {
        if (model != SupportedDeviceModel.GENERIC_WIRELESS) return model.manufacturer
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

    @SuppressLint("MissingPermission")
    private fun isAllowedTargetDevice(device: BluetoothDevice): Boolean {
        val name = runCatching { device.name }.getOrNull()
        return OnePlusNordDeviceFilter.isOnePlusNordEarbuds(name)
    }

    @SuppressLint("MissingPermission")
    private fun isLikelyAudioOrSupported(device: BluetoothDevice): Boolean {
        return isAllowedTargetDevice(device)
    }

    private fun profileLabelForAction(action: String?): String = when (action) {
        BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> "A2DP"
        BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> "HFP"
        ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> "LE Audio"
        else -> "Bluetooth Audio"
    }

    @Suppress("DEPRECATION")
    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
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
        runCatching { context.unregisterReceiver(dynamicBluetoothReceiver) }
        runCatching { activeGatt?.close() }
        activeGatt = null
        gattConnected = false
    }

    companion object {
        private const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        private const val ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED =
            "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
    }
}
