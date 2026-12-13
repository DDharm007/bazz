package com.example.integrations.oneplus

import com.example.deviceengine.DeviceCapabilities
import com.example.deviceengine.SupportedDeviceModel
import com.example.deviceengine.TouchAction
import com.example.deviceengine.TouchGesture

object OnePlusCapabilities {
    val nordBuds3R = DeviceCapabilities(
        model = SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R,
        driverSpec = "12.4 mm Titanized Dynamic Driver · Bluetooth 5.4",
        supportsAnc = false, // OnePlus Nord Buds 3R does not feature Active Noise Cancellation
        supportsTransparency = false,
        supportsAdaptiveAnc = false,
        supportsAncIntensity = false,
        supportsHardwareDspEq = false, // Proprietary Oplus HeyMelody RFCOMM channel is authenticated
        supportsAndroidAppEq = true,
        supportsBassEnhancement = true,
        supportsSpatialAudio = true,
        supportsIndividualEarbudRing = false, // Requires proprietary vendor GATT/RFCOMM auth; A2DP audio fallback supported
        supportsCaseBatteryViaBleAdv = true,
        supportsTouchCustomization = true,
        supportedGestures = listOf(
            TouchGesture.SINGLE_TAP,
            TouchGesture.DOUBLE_TAP,
            TouchGesture.TRIPLE_TAP,
            TouchGesture.LONG_PRESS
        ),
        supportedTouchActions = listOf(
            TouchAction.PLAY_PAUSE,
            TouchAction.NEXT_TRACK,
            TouchAction.PREVIOUS_TRACK,
            TouchAction.VOLUME_UP,
            TouchAction.VOLUME_DOWN,
            TouchAction.VOICE_ASSISTANT,
            TouchAction.DISABLED
        ),
        manufacturerAudioPresets = listOf("Balanced", "Serenade", "Bass"),
        protocolNotes = "Reads live Bluetooth HFP battery, GATT Battery Service (0x180F), Device Info (0x180A), and BLE Fast Pair / Oplus battery advertisements. Hardware DSP EQ and individual bud chime use authenticated Oplus channels; BAZZ applies real Android audiofx DSP and A2DP locate audio transparently."
    )
}
