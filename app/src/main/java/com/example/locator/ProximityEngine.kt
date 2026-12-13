package com.example.locator

enum class ProximityZone(
    val label: String,
    val guidance: String,
    val normalizedStrength: Float
) {
    VERY_CLOSE(
        label = "VERY CLOSE",
        guidance = "Strong BLE signal right nearby. Check cushions, pockets, or surfaces.",
        normalizedStrength = 0.95f
    ),
    NEARBY(
        label = "NEARBY",
        guidance = "Your earbuds are in the same room. Walk slowly and watch signal strength rise.",
        normalizedStrength = 0.72f
    ),
    GETTING_FARTHER(
        label = "GETTING FARTHER",
        guidance = "Signal is weakening. Try turning around and walking back toward your last strong spot.",
        normalizedStrength = 0.45f
    ),
    WEAK_SIGNAL(
        label = "WEAK SIGNAL",
        guidance = "Faint BLE advertisement detected. Move to another room or closer to the last-known location.",
        normalizedStrength = 0.22f
    ),
    SIGNAL_LOST(
        label = "SIGNAL LOST",
        guidance = "No active BLE advertisement detected. Case may be closed, out of range, or battery depleted.",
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
            filteredRssi >= -56f -> ProximityZone.VERY_CLOSE
            filteredRssi >= -70f && trend == SignalTrend.MOVING_AWAY -> ProximityZone.GETTING_FARTHER
            filteredRssi >= -72f -> ProximityZone.NEARBY
            filteredRssi >= -84f && trend == SignalTrend.MOVING_AWAY -> ProximityZone.GETTING_FARTHER
            filteredRssi >= -92f -> ProximityZone.WEAK_SIGNAL
            else -> ProximityZone.SIGNAL_LOST
        }
    }

    /**
     * Converts filtered RSSI (-100..-35 dBm) into a 0..1 visual meter bar only (never physical meters).
     */
    fun normalizedSignalMeter(filteredRssi: Float?): Float {
        if (filteredRssi == null) return 0f
        return ((filteredRssi + 100f) / 62f).coerceIn(0f, 1f)
    }
}
