package com.example.locator

import kotlin.math.abs
import kotlin.math.sqrt

enum class SignalTrend(val label: String) {
    APPROACHING("Getting Closer"),
    STEADY("Signal Steady"),
    MOVING_AWAY("Getting Farther"),
    UNKNOWN("Sampling…")
}

data class FilteredRssiSnapshot(
    val rawRssi: Int,
    val filteredRssi: Float,
    val stabilityPercent: Int,
    val trend: SignalTrend,
    val history: List<Float>,
    val lastTimestampMs: Long
)

/**
 * Median + Exponential Moving Average (EMA) RSSI filter to suppress BLE multipath jitter
 * without translating RSSI into guaranteed physical distances.
 */
class RssiFilter(
    private val alpha: Float = 0.28f,
    private val maxHistory: Int = 36
) {
    private val rawWindow = ArrayDeque<Int>()
    private val filteredHistory = ArrayDeque<Float>()
    private var currentEma: Float? = null

    fun reset() {
        rawWindow.clear()
        filteredHistory.clear()
        currentEma = null
    }

    fun pushSample(rssi: Int, timestampMs: Long = System.currentTimeMillis()): FilteredRssiSnapshot {
        val clamped = rssi.coerceIn(-110, -20)
        rawWindow.addLast(clamped)
        if (rawWindow.size > 5) rawWindow.removeFirst()

        val sorted = rawWindow.sorted()
        val median = sorted[sorted.size / 2].toFloat()

        val nextEma = currentEma?.let { prev ->
            alpha * median + (1f - alpha) * prev
        } ?: median
        currentEma = nextEma

        filteredHistory.addLast(nextEma)
        if (filteredHistory.size > maxHistory) filteredHistory.removeFirst()

        val stability = computeStability(rawWindow)
        val trend = computeTrend(filteredHistory)

        return FilteredRssiSnapshot(
            rawRssi = clamped,
            filteredRssi = nextEma,
            stabilityPercent = stability,
            trend = trend,
            history = filteredHistory.toList(),
            lastTimestampMs = timestampMs
        )
    }

    private fun computeStability(samples: Collection<Int>): Int {
        if (samples.size < 2) return 100
        val mean = samples.average()
        val variance = samples.map { (it - mean) * (it - mean) }.average()
        val stdDev = sqrt(variance)
        // Standard deviation of 0 dB -> 100% stable, >= 12 dB -> 15% stable
        return (100 - (stdDev * 7.0)).toInt().coerceIn(15, 100)
    }

    private fun computeTrend(history: ArrayDeque<Float>): SignalTrend {
        if (history.size < 4) return SignalTrend.UNKNOWN
        val list = history.toList()
        val recent = list.takeLast(2).average()
        val earlier = list.dropLast(2).takeLast(3).average()
        val delta = recent - earlier
        return when {
            delta >= 2.2 -> SignalTrend.APPROACHING
            delta <= -2.2 -> SignalTrend.MOVING_AWAY
            abs(delta) < 2.2 -> SignalTrend.STEADY
            else -> SignalTrend.UNKNOWN
        }
    }
}
