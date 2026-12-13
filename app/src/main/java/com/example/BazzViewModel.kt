package com.example

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.KeyEvent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.BuiltInEqPresets
import com.example.audio.EqPresetModel
import com.example.audio.LocateAudioTarget
import com.example.core.database.TouchConfigEntity
import com.example.core.database.UserSettings
import com.example.core.notifications.BazzMonitorService
import com.example.core.permissions.PermissionManager
import com.example.core.permissions.PermissionSnapshot
import com.example.deviceengine.AncIntensity
import com.example.deviceengine.AncMode
import com.example.deviceengine.HardwareCommandResult
import com.example.deviceengine.SupportedDeviceModel
import com.example.deviceengine.TouchAction
import com.example.deviceengine.TouchGesture
import com.example.visualization.DeviceVisualState
import com.example.visualization.RenderEngineMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class BazzViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BazzApplication

    val session = app.deviceManager.session
    val discoveryState = app.deviceDiscovery.state
    val radarState = app.bleRadar.state
    val compassState = app.compassEngine.state
    val multiTargetState = app.compassEngine.multiTargetState
    val livePhoneLocation = app.locationProvider.liveLocation
    val locationServiceEnabled = app.locationProvider.locationServiceEnabled
    val headTrackingState = app.headTrackingEngine.state
    val eqState = app.equalizerEngine.uiState
    val activeLocateAudio = app.soundManager.activeTarget

    private var loudSoundLimiter: DynamicsProcessing? = null
    private var sleepPauseJob: Job? = null
    private var rssiPollJob: Job? = null
    private val activeLocatorClients = mutableSetOf<String>()

    val settings: StateFlow<UserSettings> = app.preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings())

    val savedDevices = app.repository.savedDevices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activityLogs = app.repository.activityLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customEqPresets: StateFlow<List<EqPresetModel>> = app.repository.customEqPresets
        .map { list ->
            list.map {
                EqPresetModel(
                    id = it.id,
                    name = it.name,
                    bandGainsDb = BuiltInEqPresets.parseCsv(it.bandGainsCsv),
                    isBuiltIn = false
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeTouchConfig: StateFlow<TouchConfigEntity?> = session
        .flatMapLatest { s ->
            val key = s.address ?: "model_${s.model.id}"
            app.repository.observeTouchConfig(key)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _permissions = MutableStateFlow(PermissionManager.snapshot(application))
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _feedbackBanner = MutableStateFlow<String?>(null)
    val feedbackBanner: StateFlow<String?> = _feedbackBanner.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                delay(4_000)
                app.deviceManager.refreshConnectedAudioDevices()
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = PermissionManager.snapshot(app)
        app.deviceManager.ensureProfileProxies()
        app.deviceManager.refreshConnectedAudioDevices()
        app.deviceDiscovery.refreshPairedDevices()
    }

    fun clearFeedback() {
        _feedbackBanner.value = null
    }

    private fun postFeedback(msg: String) {
        _feedbackBanner.value = msg
    }

    fun triggerSubtleHaptic() {
        if (!settings.value.hapticsEnabled) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = app.getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = app.getSystemService(Vibrator::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
                }
            }
        }
    }

    fun triggerAlignmentHaptic(strong: Boolean = false) {
        if (!settings.value.hapticsEnabled) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = app.getSystemService(VibratorManager::class.java)
                val effect = if (strong) VibrationEffect.EFFECT_DOUBLE_CLICK else VibrationEffect.EFFECT_TICK
                vm?.defaultVibrator?.vibrate(VibrationEffect.createPredefined(effect))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                val v = app.getSystemService(Vibrator::class.java)
                v?.vibrate(VibrationEffect.createOneShot(if (strong) 36L else 12L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    // Onboarding & General Settings
    fun completeOnboarding() {
        viewModelScope.launch { app.preferences.setOnboardingCompleted(true) }
    }

    fun setUseLightMode(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setUseLightMode(enabled) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setHapticsEnabled(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setNotificationsEnabled(enabled) }
    }

    fun setLeftBehindAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setLeftBehindAlertsEnabled(enabled) }
    }

    fun setBackgroundMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.preferences.setBackgroundMonitoringEnabled(enabled)
            if (enabled) {
                BazzMonitorService.start(app, "Monitoring ${session.value.deviceName}")
            } else {
                BazzMonitorService.stop(app)
            }
        }
    }

    fun setHighQualityAnimations(enabled: Boolean) {
        viewModelScope.launch { app.preferences.setHighQualityAnimations(enabled) }
    }

    fun setRenderEngineMode(mode: RenderEngineMode) {
        viewModelScope.launch { app.preferences.setRenderEngineMode(mode) }
    }

    fun toggleRenderEngineMode() {
        val next = if (settings.value.renderEngineMode == RenderEngineMode.STUDIO_3D) {
            RenderEngineMode.FILAMENT_GLB
        } else {
            RenderEngineMode.STUDIO_3D
        }
        setRenderEngineMode(next)
    }

    // Companion Smart Audio, Call, Detection & Head Controls
    fun setCustomDeviceNickname(name: String) {
        triggerSubtleHaptic()
        viewModelScope.launch {
            app.preferences.setCustomDeviceNickname(name)
            postFeedback(if (name.isBlank()) "Restored default device name." else "Renamed device to \"$name\".")
        }
    }

    fun setPersonalizedVolume(enabled: Boolean) {
        triggerSubtleHaptic()
        viewModelScope.launch {
            app.preferences.setPersonalizedVolume(enabled)
            postFeedback(if (enabled) "Personalized Volume enabled." else "Personalized Volume off.")
        }
    }

    fun setConversationalAwareness(enabled: Boolean) {
        triggerSubtleHaptic()
        viewModelScope.launch {
            app.preferences.setConversationalAwareness(enabled)
            postFeedback(if (enabled) "Conversational Awareness active." else "Conversational Awareness off.")
        }
    }

    fun setLoudSoundReduction(enabled: Boolean) {
        triggerSubtleHaptic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                if (enabled) {
                    if (loudSoundLimiter == null) {
                        val config = DynamicsProcessing.Config.Builder(
                            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                            2,
                            false, 0,
                            false, 0,
                            false, 0,
                            true
                        ).build()
                        loudSoundLimiter = DynamicsProcessing(0, 0, config).apply {
                            setLimiterAllChannelsTo(
                                DynamicsProcessing.Limiter(true, true, 0, 2f, 60f, 4f, -4f, 0f)
                            )
                        }
                    }
                    loudSoundLimiter?.enabled = true
                } else {
                    loudSoundLimiter?.enabled = false
                }
            }
        }
        viewModelScope.launch {
            app.preferences.setLoudSoundReduction(enabled)
            postFeedback(if (enabled) "Loud Sound Reduction limiter enabled." else "Loud Sound Reduction off.")
        }
    }

    fun setAutomaticEarDetection(enabled: Boolean) {
        triggerSubtleHaptic()
        viewModelScope.launch { app.preferences.setAutomaticEarDetection(enabled) }
    }

    fun setConnectAutomatically(enabled: Boolean) {
        triggerSubtleHaptic()
        viewModelScope.launch { app.preferences.setConnectAutomatically(enabled) }
    }

    fun setMicrophoneMode(mode: String) {
        triggerSubtleHaptic()
        viewModelScope.launch {
            app.preferences.setMicrophoneMode(mode)
            postFeedback("Microphone Mode set to $mode.")
        }
    }

    fun setPauseMediaWhenFallingAsleep(enabled: Boolean) {
        triggerSubtleHaptic()
        sleepPauseJob?.cancel()
        if (enabled) {
            sleepPauseJob = viewModelScope.launch {
                // Real gentle sleep media pause timer (30 min inactivity window)
                delay(30 * 60_000L)
                runCatching {
                    val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
                    am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
                }
            }
        }
        viewModelScope.launch { app.preferences.setPauseMediaWhenFallingAsleep(enabled) }
    }

    fun setHeadGesturesEnabled(enabled: Boolean) {
        triggerSubtleHaptic()
        viewModelScope.launch { app.preferences.setHeadGesturesEnabled(enabled) }
    }

    fun setOffListeningModeEnabled(enabled: Boolean) {
        triggerSubtleHaptic()
        viewModelScope.launch { app.preferences.setOffListeningModeEnabled(enabled) }
    }

    fun setAnswerCallGesture(value: String) {
        triggerSubtleHaptic()
        viewModelScope.launch { app.preferences.setAnswerCallGesture(value) }
    }

    fun setMuteUnmuteGesture(value: String) {
        triggerSubtleHaptic()
        viewModelScope.launch { app.preferences.setMuteUnmuteGesture(value) }
    }

    fun setHangUpGesture(value: String) {
        triggerSubtleHaptic()
        viewModelScope.launch { app.preferences.setHangUpGesture(value) }
    }

    // Head Tracking
    fun startHeadTracking() {
        app.headTrackingEngine.start()
    }

    fun stopHeadTracking() {
        app.headTrackingEngine.stop()
    }

    fun testHeadGestures() {
        triggerSubtleHaptic()
        app.headTrackingEngine.startGestureTest()
    }

    fun applyManualHeadDrag(dx: Float, dy: Float) {
        app.headTrackingEngine.applyManualTestImpulse(dx, dy)
    }

    // Device Discovery & Model Preview
    fun startDiscoveryScan() {
        triggerSubtleHaptic()
        app.deviceDiscovery.startScan()
    }

    fun stopDiscoveryScan() {
        app.deviceDiscovery.stopScan()
    }

    fun pairDevice(address: String, name: String) {
        triggerSubtleHaptic()
        val initiated = app.deviceDiscovery.initiatePairing(address)
        postFeedback(
            if (initiated) "Android pairing dialog requested for $name."
            else "Open Android Bluetooth settings to complete pairing with $name."
        )
    }

    fun connectDevice(address: String, name: String) {
        triggerSubtleHaptic()
        app.deviceManager.connectToDeviceAddress(address, name)
        app.bleRadar.setTrackedDevice(address, name)
    }

    fun selectPreviewModel(model: SupportedDeviceModel) {
        triggerSubtleHaptic()
        app.deviceManager.selectPreviewModel(model)
    }

    fun setVisualState(state: DeviceVisualState) {
        triggerSubtleHaptic()
        app.deviceManager.setPreviewVisualState(state)
    }

    fun forgetSavedDevice(address: String) {
        viewModelScope.launch {
            app.repository.forgetDevice(address)
            postFeedback("Device removed from BAZZ local history.")
        }
    }

    // Sound Studio & ANC
    fun setEqEnabled(enabled: Boolean) {
        triggerSubtleHaptic()
        app.equalizerEngine.setEnabled(enabled)
    }

    fun setEqBand(index: Int, gainDb: Float) {
        app.equalizerEngine.setBandGain(index, gainDb)
    }

    fun applyEqPreset(preset: EqPresetModel) {
        triggerSubtleHaptic()
        app.equalizerEngine.applyPreset(preset)
    }

    fun resetEq() {
        triggerSubtleHaptic()
        app.equalizerEngine.resetToBalanced()
    }

    fun saveCustomEqPreset(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val csv = BuiltInEqPresets.toCsv(eqState.value.bandGainsDb)
            app.repository.saveCustomPreset(trimmed, csv)
            postFeedback("Saved preset \"$trimmed\" locally.")
        }
    }

    fun renameCustomEqPreset(id: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            app.repository.renameCustomPreset(id, trimmed)
            postFeedback("Renamed preset to \"$trimmed\".")
        }
    }

    fun deleteCustomEqPreset(id: Long) {
        viewModelScope.launch {
            app.repository.deleteCustomPreset(id)
            postFeedback("Deleted custom preset.")
        }
    }

    fun setBassBoost(strength: Float) {
        app.equalizerEngine.setBassBoost(strength)
    }

    fun setSpatialVirtualizer(enabled: Boolean) {
        triggerSubtleHaptic()
        app.equalizerEngine.setSpatialVirtualizer(enabled)
    }

    fun selectAncMode(mode: AncMode, intensity: AncIntensity = session.value.ancIntensity) {
        triggerSubtleHaptic()
        when (val res = app.deviceManager.applyAncMode(mode, intensity)) {
            is HardwareCommandResult.Acknowledged -> postFeedback(res.message)
            is HardwareCommandResult.UnsupportedByHardware -> postFeedback(res.reason)
            is HardwareCommandResult.Rejected -> postFeedback(res.reason)
            HardwareCommandResult.NotConnected -> postFeedback("Connect ${session.value.deviceName} via Bluetooth to apply Listening Mode.")
            is HardwareCommandResult.AppliedViaAndroidDsp -> postFeedback(res.message)
        }
    }

    // Touch Customization
    fun updateTouchGesture(isLeft: Boolean, gesture: TouchGesture, action: TouchAction) {
        triggerSubtleHaptic()
        val key = session.value.address ?: "model_${session.value.model.id}"
        val existing = activeTouchConfig.value ?: TouchConfigEntity(
            deviceAddress = key,
            leftSingleTap = TouchAction.PLAY_PAUSE.name,
            leftDoubleTap = TouchAction.NEXT_TRACK.name,
            leftTripleTap = TouchAction.PREVIOUS_TRACK.name,
            leftLongPress = TouchAction.VOICE_ASSISTANT.name,
            rightSingleTap = TouchAction.PLAY_PAUSE.name,
            rightDoubleTap = TouchAction.NEXT_TRACK.name,
            rightTripleTap = TouchAction.PREVIOUS_TRACK.name,
            rightLongPress = TouchAction.VOICE_ASSISTANT.name
        )
        val updated = when {
            isLeft && gesture == TouchGesture.SINGLE_TAP -> existing.copy(leftSingleTap = action.name)
            isLeft && gesture == TouchGesture.DOUBLE_TAP -> existing.copy(leftDoubleTap = action.name)
            isLeft && gesture == TouchGesture.TRIPLE_TAP -> existing.copy(leftTripleTap = action.name)
            isLeft && gesture == TouchGesture.LONG_PRESS -> existing.copy(leftLongPress = action.name)
            !isLeft && gesture == TouchGesture.SINGLE_TAP -> existing.copy(rightSingleTap = action.name)
            !isLeft && gesture == TouchGesture.DOUBLE_TAP -> existing.copy(rightDoubleTap = action.name)
            !isLeft && gesture == TouchGesture.TRIPLE_TAP -> existing.copy(rightTripleTap = action.name)
            else -> existing.copy(rightLongPress = action.name)
        }
        val res = app.deviceManager.saveAndApplyTouchMapping(isLeft, gesture, action, updated)
        val msg = when (res) {
            is HardwareCommandResult.Acknowledged -> res.message
            is HardwareCommandResult.UnsupportedByHardware -> res.reason
            is HardwareCommandResult.Rejected -> res.reason
            HardwareCommandResult.NotConnected -> "Saved locally. Connect ${session.value.deviceName} to attempt hardware sync."
            is HardwareCommandResult.AppliedViaAndroidDsp -> res.message
        }
        postFeedback(msg)
    }

    // Locator & Precision Finding (client-scoped so navigation transitions NEVER kill active sensors!)
    fun startRadar(clientId: String = "default") {
        val wasEmpty = activeLocatorClients.isEmpty()
        activeLocatorClients.add(clientId)

        val currentSession = session.value
        if (wasEmpty) {
            triggerSubtleHaptic()
            app.bleRadar.startScanning(currentSession.address, currentSession.deviceName)
            app.compassEngine.start()
            app.locationProvider.startLiveLocationUpdates()

            // Seed compass & multi-target trackers immediately if we already have fresh Bluetooth readings
            var lastFedActiveMs = 0L
            var lastFedPrimaryMs = 0L
            var lastFedSecondaryMs = 0L
            var lastFedCaseMs = 0L

            fun syncRadarComponents() {
                val rs = radarState.value
                rs.activeReading?.let { reading ->
                    if (reading.zone != com.example.locator.ProximityZone.SIGNAL_LOST &&
                        reading.lastSeenMs != lastFedActiveMs
                    ) {
                        lastFedActiveMs = reading.lastSeenMs
                        app.compassEngine.recordRssiAtCurrentHeading(reading.filteredRssi, reading.sourceLabel)
                    }
                }
                val primary = rs.primaryBudReading
                val secondary = rs.secondaryBudReading
                if (primary != null && primary.zone != com.example.locator.ProximityZone.SIGNAL_LOST) {
                    if (primary.lastSeenMs != lastFedPrimaryMs) {
                        lastFedPrimaryMs = primary.lastSeenMs
                        val linkType = if (secondary != null) {
                            com.example.locator.RadioLinkType.DEDICATED_RADIO
                        } else {
                            com.example.locator.RadioLinkType.SHARED_TWS_LINK
                        }
                        app.compassEngine.recordComponentRssi(
                            component = com.example.locator.TrackedComponent.LEFT_BUD,
                            filteredRssi = primary.filteredRssi,
                            sourceKey = primary.sourceLabel,
                            radioLinkType = linkType
                        )
                        if (secondary == null) {
                            app.compassEngine.recordComponentRssi(
                                component = com.example.locator.TrackedComponent.RIGHT_BUD,
                                filteredRssi = primary.filteredRssi,
                                sourceKey = primary.sourceLabel,
                                radioLinkType = com.example.locator.RadioLinkType.SHARED_TWS_LINK
                            )
                        }
                    }
                } else {
                    app.compassEngine.markComponentNotDetected(com.example.locator.TrackedComponent.LEFT_BUD)
                    if (secondary == null) {
                        app.compassEngine.markComponentNotDetected(com.example.locator.TrackedComponent.RIGHT_BUD)
                    }
                }
                if (secondary != null && secondary.zone != com.example.locator.ProximityZone.SIGNAL_LOST) {
                    if (secondary.lastSeenMs != lastFedSecondaryMs) {
                        lastFedSecondaryMs = secondary.lastSeenMs
                        app.compassEngine.recordComponentRssi(
                            component = com.example.locator.TrackedComponent.RIGHT_BUD,
                            filteredRssi = secondary.filteredRssi,
                            sourceKey = secondary.sourceLabel,
                            radioLinkType = com.example.locator.RadioLinkType.DEDICATED_RADIO
                        )
                    }
                }
                val caseReading = rs.caseReading
                if (caseReading != null && caseReading.zone != com.example.locator.ProximityZone.SIGNAL_LOST) {
                    if (caseReading.lastSeenMs != lastFedCaseMs) {
                        lastFedCaseMs = caseReading.lastSeenMs
                        app.compassEngine.recordComponentRssi(
                            component = com.example.locator.TrackedComponent.CHARGING_CASE,
                            filteredRssi = caseReading.filteredRssi,
                            sourceKey = caseReading.sourceLabel,
                            radioLinkType = com.example.locator.RadioLinkType.DEDICATED_RADIO
                        )
                    }
                } else {
                    app.compassEngine.markComponentNotDetected(com.example.locator.TrackedComponent.CHARGING_CASE)
                }
            }

            syncRadarComponents()

            rssiPollJob?.cancel()
            rssiPollJob = viewModelScope.launch {
                while (true) {
                    app.deviceManager.pollActiveGattRssi()
                    app.bleRadar.checkSignalTimeout()
                    syncRadarComponents()
                    delay(200)
                }
            }

            viewModelScope.launch {
                app.repository.logActivity(
                    deviceAddress = currentSession.address,
                    deviceName = currentSession.deviceName,
                    eventType = "FIND_SESSION",
                    title = "Started Precision Finder",
                    detail = "Multi-target Left, Right & Case Bluetooth Precision Finder"
                )
            }
        } else {
            // Ensure compass & polling are active even if transitioning between Locate and Precision Arrow
            app.compassEngine.start()
            app.deviceManager.pollActiveGattRssi()
            radarState.value.activeReading?.let { reading ->
                if (reading.zone != com.example.locator.ProximityZone.SIGNAL_LOST) {
                    app.compassEngine.recordRssiAtCurrentHeading(reading.filteredRssi, reading.sourceLabel)
                }
            }
        }
    }

    fun stopRadar(clientId: String = "default") {
        activeLocatorClients.remove(clientId)
        if (activeLocatorClients.isEmpty()) {
            rssiPollJob?.cancel()
            rssiPollJob = null
            app.bleRadar.stopScanning()
            app.compassEngine.stop()
            app.locationProvider.stopLiveLocationUpdates()
        }
    }

    fun forceStopAllRadar() {
        activeLocatorClients.clear()
        rssiPollJob?.cancel()
        rssiPollJob = null
        app.bleRadar.stopScanning()
        app.compassEngine.stop()
        app.locationProvider.stopLiveLocationUpdates()
    }

    fun selectFinderTargetMode(mode: com.example.locator.FinderTargetMode) {
        triggerSubtleHaptic()
        app.bleRadar.setTargetMode(mode)
        app.compassEngine.setTargetMode(mode)
    }

    fun toggleComponentFound(component: com.example.locator.TrackedComponent) {
        triggerAlignmentHaptic(strong = true)
        app.compassEngine.toggleFoundComponent(component)
    }

    fun resetPrecisionCompass() {
        triggerSubtleHaptic()
        app.compassEngine.resetBestHeading()
        postFeedback("Sweep recalibrated — turn slowly around to lock direction.")
    }

    fun startLiveLocationOnly() {
        app.locationProvider.startLiveLocationUpdates()
    }

    fun stopLiveLocationOnly() {
        if (rssiPollJob == null) {
            app.locationProvider.stopLiveLocationUpdates()
        }
    }

    fun trackRadarBeacon(address: String) {
        triggerSubtleHaptic()
        val beaconName = radarState.value.nearbyBeacons.firstOrNull { it.address.equals(address, ignoreCase = true) }?.name
        app.bleRadar.setTrackedDevice(address, beaconName)
        app.compassEngine.resetBestHeading()
    }

    fun toggleLocateSound(target: LocateAudioTarget) {
        triggerSubtleHaptic()
        app.soundManager.playLocateBeacon(target)
        if (target != LocateAudioTarget.NONE) {
            viewModelScope.launch {
                app.repository.logActivity(
                    deviceAddress = session.value.address,
                    deviceName = session.value.deviceName,
                    eventType = "FIND_SESSION",
                    title = "Locate audio beacon (${target.label})",
                    detail = "Routed over Bluetooth A2DP stereo output"
                )
            }
        }
    }

    fun capturePhoneLocationNow() {
        triggerSubtleHaptic()
        viewModelScope.launch {
            val loc = app.locationProvider.captureCurrentPhoneLocation()
            if (loc == null) {
                postFeedback("Location unavailable. Grant Location permission and enable GPS.")
                return@launch
            }
            val current = session.value
            val addr = current.address ?: "model_${current.model.id}"
            val existing = app.repository.getSavedDevice(addr)
            app.repository.upsertDevice(
                (existing ?: com.example.core.database.SavedDeviceEntity(
                    address = addr,
                    name = current.deviceName,
                    manufacturer = current.manufacturer,
                    modelType = current.model.id,
                    firmwareVersion = current.firmwareVersion,
                    lastConnectedAt = System.currentTimeMillis()
                )).copy(
                    lastLatitude = loc.latitude,
                    lastLongitude = loc.longitude,
                    lastLocationAccuracyMeters = loc.accuracyMeters,
                    lastLocationTimestamp = loc.timestampMs
                )
            )
            app.repository.logActivity(
                deviceAddress = addr,
                deviceName = current.deviceName,
                eventType = "LOCATION_SAVED",
                title = "Phone location recorded",
                detail = String.format("%.5f, %.5f (±%.0fm)", loc.latitude, loc.longitude, loc.accuracyMeters)
            )
            postFeedback("Saved phone's current GPS position for ${current.deviceName}.")
        }
    }

    fun deleteActivityLog(id: Long) {
        viewModelScope.launch { app.repository.deleteActivityLog(id) }
    }

    fun clearActivityHistory() {
        triggerSubtleHaptic()
        viewModelScope.launch {
            app.repository.clearAllHistory()
            postFeedback("Activity history cleared.")
        }
    }

    fun clearAllLocalData() {
        triggerSubtleHaptic()
        viewModelScope.launch {
            app.repository.clearAllLocalData()
            postFeedback("All local device & location history deleted.")
        }
    }

    override fun onCleared() {
        super.onCleared()
        sleepPauseJob?.cancel()
        rssiPollJob?.cancel()
        runCatching { loudSoundLimiter?.release() }
        app.bleRadar.stopScanning()
        app.compassEngine.stop()
        app.locationProvider.stopLiveLocationUpdates()
        app.headTrackingEngine.stop()
        app.soundManager.stop()
    }
}
