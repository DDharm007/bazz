package com.example.deviceengine

import com.example.visualization.DeviceVisualState
import com.example.visualization.TelemetrySource

enum class ConnectionStatus(val label: String) {
    CONNECTED("Connected"),
    CONNECTING("Connecting…"),
    DISCONNECTED("Disconnected"),
    BLUETOOTH_OFF("Bluetooth Off")
}

data class BatteryComponentState(
    val percentage: Int? = null, // null = unavailable (never invented)
    val isCharging: Boolean? = null, // null = not exposed by hardware
    val isHardwareVerified: Boolean = false
) {
    val isLow: Boolean
        get() = percentage != null && percentage in 1..20
    val isFull: Boolean
        get() = percentage != null && percentage >= 99
}

data class DeviceBatterySnapshot(
    val left: BatteryComponentState = BatteryComponentState(),
    val right: BatteryComponentState = BatteryComponentState(),
    val caseBattery: BatteryComponentState = BatteryComponentState(),
    val combinedHfpPercent: Int? = null,
    val usbCableConnected: Boolean? = null, // Only non-null when explicitly reported by hardware
    val lastUpdatedMs: Long? = null,
    val sourceNote: String = "No live battery reading yet"
) {
    val hasAnyReading: Boolean
        get() = left.percentage != null || right.percentage != null ||
            caseBattery.percentage != null || combinedHfpPercent != null

    val anyLowBattery: Boolean
        get() = left.isLow || right.isLow || caseBattery.isLow ||
            (combinedHfpPercent != null && combinedHfpPercent in 1..20)
}

data class DiscoveredDevice(
    val address: String,
    val name: String,
    val manufacturer: String,
    val matchedModel: SupportedDeviceModel,
    val isPaired: Boolean,
    val isConnected: Boolean,
    val rssi: Int? = null,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class TouchMappingState(
    val leftMappings: Map<TouchGesture, TouchAction> = mapOf(
        TouchGesture.SINGLE_TAP to TouchAction.PLAY_PAUSE,
        TouchGesture.DOUBLE_TAP to TouchAction.NEXT_TRACK,
        TouchGesture.TRIPLE_TAP to TouchAction.PREVIOUS_TRACK,
        TouchGesture.LONG_PRESS to TouchAction.VOICE_ASSISTANT
    ),
    val rightMappings: Map<TouchGesture, TouchAction> = mapOf(
        TouchGesture.SINGLE_TAP to TouchAction.PLAY_PAUSE,
        TouchGesture.DOUBLE_TAP to TouchAction.NEXT_TRACK,
        TouchGesture.TRIPLE_TAP to TouchAction.PREVIOUS_TRACK,
        TouchGesture.LONG_PRESS to TouchAction.VOICE_ASSISTANT
    ),
    val lastApplyMessage: String? = null,
    val hardwareAcknowledged: Boolean = false
)

data class ActiveDeviceSession(
    val address: String? = null,
    val deviceName: String = "OnePlus Nord Buds 3R",
    val manufacturer: String = "OnePlus",
    val model: SupportedDeviceModel = SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R,
    val capabilities: DeviceCapabilities,
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val activeProfileLabel: String? = null,
    val liveRssiDbm: Int? = null,
    val firmwareVersion: String? = null,
    val battery: DeviceBatterySnapshot = DeviceBatterySnapshot(),
    val visualState: DeviceVisualState = DeviceVisualState.CASE_OPEN,
    val telemetrySource: TelemetrySource = TelemetrySource.INTERACTIVE_PREVIEW,
    val activeAncMode: AncMode = AncMode.OFF,
    val ancIntensity: AncIntensity = AncIntensity.MODERATE,
    val ancStatusNote: String? = null,
    val bassBoostEnabled: Boolean = false,
    val spatialAudioEnabled: Boolean = false,
    val gattVendorChannelAvailable: Boolean = false
)
