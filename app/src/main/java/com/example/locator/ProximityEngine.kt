package com.example.locator

import kotlin.math.pow

enum class ProximityZone(
    val label: String,
    val shortPhrase: String,
    val guidance: String,
    val normalizedStrength: Float
) {
    VERY_CLOSE(
        label = "HERE",
        shortPhrase = "right nearby",
        guidance = "Strong Bluetooth signal right beside you. Check cushions, pockets, or desk.",
        normalizedStrength = 0.96f
    ),
    NEARBY(
        label = "NEARBY",
        shortPhrase = "nearby",
        guidance = "Your earbuds are in the same room. Follow the arrow slowly as signal rises.",
        normalizedStrength = 0.74f
    ),
    GETTING_FARTHER(
        label = "FARTHER",
        shortPhrase = "moving away",
        guidance = "Signal is weakening. Turn back toward the arrow direction.",
        normalizedStrength = 0.44f
    ),
    WEAK_SIGNAL(
        label = "WEAK SIGNAL",
        shortPhrase = "farther away",
        guidance = "Faint signal detected. Move slowly in the arrow direction or closer to the saved spot.",
        normalizedStrength = 0.24f
    ),
    SIGNAL_LOST(
        label = "SEARCHING",
        shortPhrase = "searching",
        guidance = "Waiting for live Bluetooth signal. Walk around slowly or follow the saved GPS spot.",
        normalizedStrength = 0.0f
    )
}

object ProximityEngine {
    const val SIGNAL_TIMEOUT_MS = 10_000L

    fun classify(
        filteredRssi: Float?,
        trend: SignalTrend,
        lastSeenMs: Long?,
        nowMs: Long = System.currentTimeMillis()
    ): ProximityZone {
        if (filteredRssi == null || lastSeenMs == null || (nowMs - lastSeenMs) > SIGNAL_TIMEOUT_MS) {
            return ProximityZone.SIGNAL_LOST
        }
        return when {
            filteredRssi >= -53f -> ProximityZone.VERY_CLOSE
            filteredRssi >= -70f && trend == SignalTrend.MOVING_AWAY -> ProximityZone.GETTING_FARTHER
            filteredRssi >= -72f -> ProximityZone.NEARBY
            filteredRssi >= -85f && trend == SignalTrend.MOVING_AWAY -> ProximityZone.GETTING_FARTHER
            filteredRssi >= -95f -> ProximityZone.WEAK_SIGNAL
            else -> ProximityZone.SIGNAL_LOST
        }
    }

    /**
     * Converts filtered RSSI (-100..-35 dBm) into a 0..1 normalized meter value.
     */
    fun normalizedSignalMeter(filteredRssi: Float?): Float {
        if (filteredRssi == null) return 0f
        return ((filteredRssi + 100f) / 62f).coerceIn(0f, 1f)
    }

    /**
     * Log-distance path-loss estimate from filtered Bluetooth RSSI (txPower ~= -57 dBm @ 1m, n = 2.4 indoors).
     * Clearly labeled in UI as an estimate when derived from Bluetooth RSSI.
     */
    fun estimateDistanceMeters(
        filteredRssi: Float,
        txPowerAt1m: Float = -57f,
        pathLossExponent: Float = 2.4f
    ): Float {
        val ratio = (txPowerAt1m - filteredRssi) / (10f * pathLossExponent)
        val raw = 10.0.pow(ratio.toDouble()).toFloat()
        return raw.coerceIn(0.2f, 25f)
    }

    fun formatDistance(meters: Float, useFeet: Boolean = false): Pair<String, String> {
        return if (useFeet) {
            val feet = meters * 3.28084f
            when {
                feet < 1.5f -> "< 1.5" to "ft"
                feet < 100f -> String.format("%.1f", feet) to "ft"
                else -> "${feet.toInt()}" to "ft"
            }
        } else {
            when {
                meters < 0.5f -> "< 0.5" to "m"
                meters < 100f -> String.format("%.1f", meters) to "m"
                meters < 1000f -> "${meters.toInt()}" to "m"
                else -> String.format("%.2f", meters / 1000f) to "km"
            }
        }
    }

    fun directionalPhrase(relativeAngleDeg: Float, distanceMeters: Float?): String {
        if (distanceMeters != null && distanceMeters <= 0.65f) return "here"
        val normalized = ((relativeAngleDeg + 540f) % 360f) - 180f
        return when {
            normalized in -22f..22f -> "ahead"
            normalized in 22f..68f -> "ahead to your right"
            normalized in 68f..125f -> "to your right"
            normalized in -68f..-22f -> "ahead to your left"
            normalized in -125f..-68f -> "to your left"
            else -> "behind you"
        }
    }
}
