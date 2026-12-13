package com.example.integrations.oneplus

import com.example.deviceengine.AncIntensity
import com.example.deviceengine.AncMode
import com.example.deviceengine.DeviceCapabilities
import com.example.deviceengine.DeviceIntegrationAdapter
import com.example.deviceengine.ParsedBleTelemetry
import com.example.deviceengine.SupportedDeviceModel
import com.example.deviceengine.TouchAction
import com.example.deviceengine.TouchGesture

class OnePlusAdapter : DeviceIntegrationAdapter {
    override val model: SupportedDeviceModel = SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R
    override val capabilities: DeviceCapabilities = OnePlusCapabilities.nordBuds3R

    override fun matchesDevice(
        name: String?,
        address: String?,
        manufacturerIds: Set<Int>
    ): Boolean {
        val normalized = name?.lowercase()?.trim().orEmpty()
        return normalized.contains("nord buds 3r") ||
            normalized.contains("nord buds 3") ||
            normalized.contains("oneplus nord buds") ||
            (normalized.contains("oneplus") && normalized.contains("buds"))
    }

    override fun parseAdvertisementBattery(
        serviceDataFe2c: ByteArray?,
        manufacturerData: Map<Int, ByteArray>
    ): ParsedBleTelemetry? {
        return OnePlusProtocol.parseFastPairBattery(serviceDataFe2c)
    }

    override fun buildAncCommandPacket(mode: AncMode, intensity: AncIntensity): ByteArray? {
        // Nord Buds 3R does not support ANC hardware
        return null
    }

    override fun buildFindEarbudPacket(left: Boolean, right: Boolean, enable: Boolean): ByteArray? {
        // Vendor RFCOMM/GATT ring requires authenticated HeyMelody session; return null so app uses A2DP fallback honestly
        return null
    }

    override fun buildTouchConfigPacket(
        isLeft: Boolean,
        gesture: TouchGesture,
        action: TouchAction
    ): ByteArray? {
        // Requires authenticated Oplus vendor characteristic
        return null
    }
}
