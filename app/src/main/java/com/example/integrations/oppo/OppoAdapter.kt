package com.example.integrations.oppo

import com.example.deviceengine.AncIntensity
import com.example.deviceengine.AncMode
import com.example.deviceengine.DeviceCapabilities
import com.example.deviceengine.DeviceIntegrationAdapter
import com.example.deviceengine.ParsedBleTelemetry
import com.example.deviceengine.SupportedDeviceModel
import com.example.deviceengine.TouchAction
import com.example.deviceengine.TouchGesture
import com.example.integrations.oneplus.OnePlusProtocol
import java.util.UUID

object OppoCapabilities {
    val encoAir5 = DeviceCapabilities(
        model = SupportedDeviceModel.OPPO_ENCO_AIR5,
        driverSpec = "12.4 mm Dynamic Driver · Active Noise Cancellation · Bluetooth 5.4",
        supportsAnc = true,
        supportsTransparency = true,
        supportsAdaptiveAnc = true,
        supportsAncIntensity = true,
        supportsHardwareDspEq = false, // Requires authenticated HeyMelody GATT/RFCOMM channel
        supportsAndroidAppEq = true,
        supportsBassEnhancement = true,
        supportsSpatialAudio = true,
        supportsIndividualEarbudRing = false, // Uses A2DP stereo channel locate tone fallback when vendor GATT unavailable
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
            TouchAction.ANC_MODE,
            TouchAction.TRANSPARENCY_MODE,
            TouchAction.DISABLED
        ),
        manufacturerAudioPresets = listOf("Original Sound", "Bass Boost", "Clear Vocals"),
        protocolNotes = "Reads real Bluetooth HFP battery, GATT Battery Service (0x180F), Device Info (0x180A), and BLE Fast Pair battery frames. ANC/Transparency & touch writes target the Oplus vendor GATT characteristic when exposed by firmware and transparently report when hardware acknowledgment is unavailable."
    )
}

object OppoProtocol {
    // Oplus / HeyMelody candidate vendor GATT control service (checked dynamically during GATT discovery)
    val VENDOR_CONTROL_SERVICE_UUID: UUID = UUID.fromString("0000fdd2-0000-1000-8000-00805f9b34fb")
    val VENDOR_CONTROL_WRITE_UUID: UUID = UUID.fromString("0000fe01-0000-1000-8000-00805f9b34fb")

    fun encodeAncFrame(mode: AncMode, intensity: AncIntensity): ByteArray {
        val modeByte: Byte = when (mode) {
            AncMode.OFF -> 0x00
            AncMode.NOISE_CANCELLATION -> 0x01
            AncMode.TRANSPARENCY -> 0x02
            AncMode.ADAPTIVE_ANC -> 0x03
        }
        val depthByte: Byte = when (intensity) {
            AncIntensity.MILD -> 0x01
            AncIntensity.MODERATE -> 0x02
            AncIntensity.MAX -> 0x03
        }
        return byteArrayOf(0xAA.toByte(), 0x04, 0x01, modeByte, depthByte)
    }

    fun encodeTouchFrame(isLeft: Boolean, gesture: TouchGesture, action: TouchAction): ByteArray {
        val sideByte: Byte = if (isLeft) 0x01 else 0x02
        val gestureByte: Byte = (gesture.ordinal + 1).toByte()
        val actionByte: Byte = action.ordinal.toByte()
        return byteArrayOf(0xAA.toByte(), 0x05, sideByte, gestureByte, actionByte)
    }
}

class OppoAdapter : DeviceIntegrationAdapter {
    override val model: SupportedDeviceModel = SupportedDeviceModel.OPPO_ENCO_AIR5
    override val capabilities: DeviceCapabilities = OppoCapabilities.encoAir5

    override fun matchesDevice(
        name: String?,
        address: String?,
        manufacturerIds: Set<Int>
    ): Boolean {
        val normalized = name?.lowercase()?.trim().orEmpty()
        return normalized.contains("enco air5") ||
            normalized.contains("enco air 5") ||
            normalized.contains("oppo enco") ||
            normalized.contains("enco air")
    }

    override fun parseAdvertisementBattery(
        serviceDataFe2c: ByteArray?,
        manufacturerData: Map<Int, ByteArray>
    ): ParsedBleTelemetry? {
        return OnePlusProtocol.parseFastPairBattery(serviceDataFe2c)
    }

    override fun buildAncCommandPacket(mode: AncMode, intensity: AncIntensity): ByteArray {
        return OppoProtocol.encodeAncFrame(mode, intensity)
    }

    override fun buildFindEarbudPacket(left: Boolean, right: Boolean, enable: Boolean): ByteArray? {
        return null
    }

    override fun buildTouchConfigPacket(
        isLeft: Boolean,
        gesture: TouchGesture,
        action: TouchAction
    ): ByteArray {
        return OppoProtocol.encodeTouchFrame(isLeft, gesture, action)
    }
}
