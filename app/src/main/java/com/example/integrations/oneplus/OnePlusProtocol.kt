package com.example.integrations.oneplus

import com.example.deviceengine.ParsedBleTelemetry
import java.util.UUID

/**
 * Protocol definitions and BLE frame parsers for OnePlus Nord Buds 3R (Oplus / Fast Pair stack).
 * Parses standard Google Fast Pair (0xFE2C) battery notification blocks and Oplus BLE vendor frames
 * without inventing values when fields are absent or invalid (0x7F / 127 = unknown per Fast Pair spec).
 */
object OnePlusProtocol {
    val FAST_PAIR_SERVICE_UUID: UUID = UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb")
    val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    val BATTERY_LEVEL_CHAR_UUID: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    val DEVICE_INFO_SERVICE_UUID: UUID = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
    val FIRMWARE_REV_CHAR_UUID: UUID = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb")

    // Known Oplus / OnePlus BLE Company Identifiers
    val VENDOR_COMPANY_IDS: Set<Int> = setOf(0x079A, 0x02B0, 0x060E)

    /**
     * Decodes Google Fast Pair Service Data (0xFE2C) battery field (types 0x33 show UI / 0x34 hide UI).
     * Per Fast Pair spec, each battery byte has bit 7 = charging flag and bits 0..6 = percentage (0..100, 127=unknown).
     */
    fun parseFastPairBattery(serviceData: ByteArray?): ParsedBleTelemetry? {
        if (serviceData == null || serviceData.size < 5) return null
        // Scan for Fast Pair battery field header: upper nibble = length (3), lower nibble = 0x3 or 0x4
        for (i in 0 until serviceData.size - 3) {
            val header = serviceData[i].toInt() and 0xFF
            val fieldLen = (header shr 4) and 0x0F
            val fieldType = header and 0x0F
            if (fieldLen == 3 && (fieldType == 0x03 || fieldType == 0x04) && i + 3 < serviceData.size) {
                val leftByte = serviceData[i + 1].toInt() and 0xFF
                val rightByte = serviceData[i + 2].toInt() and 0xFF
                val caseByte = serviceData[i + 3].toInt() and 0xFF

                val leftPct = (leftByte and 0x7F).takeIf { it in 0..100 }
                val rightPct = (rightByte and 0x7F).takeIf { it in 0..100 }
                val casePct = (caseByte and 0x7F).takeIf { it in 0..100 }

                if (leftPct != null || rightPct != null || casePct != null) {
                    return ParsedBleTelemetry(
                        leftBattery = leftPct,
                        rightBattery = rightPct,
                        caseBattery = casePct,
                        leftCharging = if (leftPct != null) (leftByte and 0x80) != 0 else null,
                        rightCharging = if (rightPct != null) (rightByte and 0x80) != 0 else null,
                        caseCharging = if (casePct != null) (caseByte and 0x80) != 0 else null,
                        lidOpen = if (fieldType == 0x03) true else null
                    )
                }
            }
        }
        return null
    }
}
