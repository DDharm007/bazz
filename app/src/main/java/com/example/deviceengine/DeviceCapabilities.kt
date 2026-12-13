package com.example.deviceengine

import com.example.visualization.EarbudModelAsset

enum class SupportedDeviceModel(
    val id: String,
    val displayName: String,
    val manufacturer: String,
    val modelAsset: EarbudModelAsset
) {
    ONEPLUS_NORD_BUDS_3R(
        id = "ONEPLUS_NORD_BUDS_3R",
        displayName = "OnePlus Nord Buds 3R",
        manufacturer = "OnePlus",
        modelAsset = EarbudModelAsset.ONEPLUS_NORD_BUDS_3R
    ),
    OPPO_ENCO_AIR5(
        id = "OPPO_ENCO_AIR5",
        displayName = "OPPO Enco Air5",
        manufacturer = "OPPO",
        modelAsset = EarbudModelAsset.OPPO_ENCO_AIR5
    ),
    GENERIC_WIRELESS(
        id = "GENERIC_WIRELESS",
        displayName = "Wireless Audio Device",
        manufacturer = "Bluetooth Audio",
        modelAsset = EarbudModelAsset.UNIVERSAL_AUDIO
    )
}

enum class AncMode(val label: String, val description: String) {
    OFF("Off", "Standard passive seal"),
    NOISE_CANCELLATION("Noise Cancellation", "Reduces ambient low-frequency noise"),
    TRANSPARENCY("Transparency", "Lets outside voices and surroundings in"),
    ADAPTIVE_ANC("Adaptive ANC", "Automatically adjusts cancellation depth")
}

enum class AncIntensity(val label: String) {
    MILD("Mild"),
    MODERATE("Moderate"),
    MAX("Max")
}

enum class TouchGesture(val label: String) {
    SINGLE_TAP("Single Tap"),
    DOUBLE_TAP("Double Tap"),
    TRIPLE_TAP("Triple Tap"),
    LONG_PRESS("Long Press")
}

enum class TouchAction(val label: String) {
    PLAY_PAUSE("Play / Pause"),
    NEXT_TRACK("Next Track"),
    PREVIOUS_TRACK("Previous Track"),
    VOLUME_UP("Volume Up"),
    VOLUME_DOWN("Volume Down"),
    VOICE_ASSISTANT("Voice Assistant"),
    ANC_MODE("Noise Cancellation"),
    TRANSPARENCY_MODE("Transparency Mode"),
    DISABLED("Disabled")
}

sealed class HardwareCommandResult {
    data class Acknowledged(val message: String) : HardwareCommandResult()
    data class AppliedViaAndroidDsp(val message: String) : HardwareCommandResult()
    data class UnsupportedByHardware(val reason: String) : HardwareCommandResult()
    data class Rejected(val reason: String) : HardwareCommandResult()
    data object NotConnected : HardwareCommandResult()
}

data class DeviceCapabilities(
    val model: SupportedDeviceModel,
    val driverSpec: String,
    val supportsAnc: Boolean,
    val supportsTransparency: Boolean,
    val supportsAdaptiveAnc: Boolean,
    val supportsAncIntensity: Boolean,
    val supportsHardwareDspEq: Boolean,
    val supportsAndroidAppEq: Boolean = true,
    val supportsBassEnhancement: Boolean,
    val supportsSpatialAudio: Boolean,
    val supportsIndividualEarbudRing: Boolean,
    val supportsCaseBatteryViaBleAdv: Boolean,
    val supportsTouchCustomization: Boolean,
    val supportedGestures: List<TouchGesture>,
    val supportedTouchActions: List<TouchAction>,
    val manufacturerAudioPresets: List<String>,
    val protocolNotes: String
)

interface DeviceIntegrationAdapter {
    val model: SupportedDeviceModel
    val capabilities: DeviceCapabilities

    fun matchesDevice(name: String?, address: String?, manufacturerIds: Set<Int> = emptySet()): Boolean

    fun parseAdvertisementBattery(
        serviceDataFe2c: ByteArray?,
        manufacturerData: Map<Int, ByteArray>
    ): ParsedBleTelemetry?

    fun buildAncCommandPacket(mode: AncMode, intensity: AncIntensity): ByteArray?
    fun buildFindEarbudPacket(left: Boolean, right: Boolean, enable: Boolean): ByteArray?
    fun buildTouchConfigPacket(isLeft: Boolean, gesture: TouchGesture, action: TouchAction): ByteArray?
}

data class ParsedBleTelemetry(
    val leftBattery: Int?,
    val rightBattery: Int?,
    val caseBattery: Int?,
    val leftCharging: Boolean?,
    val rightCharging: Boolean?,
    val caseCharging: Boolean?,
    val lidOpen: Boolean?
)
