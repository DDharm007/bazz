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
 * 1D Scalar Kalman Filter + Hampel outlier guard for Bluetooth GATT/BLE RSSI.
 * Suppresses indoor 2.4 GHz multipath spikes while tracking real walking distance changes
 * faster and more accurately than a plain moving average.
 */
class RssiFilter(
    private val processNoiseQ: Float = 0.75f,
    private val measurementNoiseR: Float = 6.2f,
    private val maxHistory: Int = 40
) {
    private val rawWindow = ArrayDeque<Int>()
    private val filteredHistory = ArrayDeque<Float>()

    private var estimateX: Float? = null
    private var errorCovarianceP: Float = 4.0f

    fun reset() {
        rawWindow.clear()
        filteredHistory.clear()
        estimateX = null
        errorCovarianceP = 4.0f
    }

    fun pushSample(rssi: Int, timestampMs: Long = System.currentTimeMillis()): FilteredRssiSnapshot {
        val clamped = rssi.coerceIn(-110, -20)
        rawWindow.addLast(clamped)
        if (rawWindow.size > 5) rawWindow.removeFirst()

        // Hampel-style spike damping: if a single reading jumps > 12 dB from recent median,
        // inflate its measurement noise R so one multipath bounce cannot corrupt the Kalman state.
        val sorted = rawWindow.sorted()
        val median = sorted[sorted.size / 2].toFloat()
        val spike = abs(clamped - median)
        val effectiveR = if (rawWindow.size >= 3 && spike > 11f) {
            measurementNoiseR * 4.5f
        } else {
            measurementNoiseR
        }

        val nextX = if (estimateX == null) {
            errorCovarianceP = 4.0f
            clamped.toFloat()
        } else {
            // Predict
            val predictedP = errorCovarianceP + processNoiseQ
            // Update
            val kalmanGain = predictedP / (predictedP + effectiveR)
            val updatedX = estimateX!! + kalmanGain * (clamped - estimateX!!)
            errorCovarianceP = (1f - kalmanGain) * predictedP
            updatedX
        }
        estimateX = nextX

        filteredHistory.addLast(nextX)
        if (filteredHistory.size > maxHistory) filteredHistory.removeFirst()

        val stability = computeStability(rawWindow)
        val trend = computeTrend(filteredHistory)

        return FilteredRssiSnapshot(
            rawRssi = clamped,
            filteredRssi = nextX,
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
        return (100 - (stdDev * 7.0)).toInt().coerceIn(15, 100)
    }

    private fun computeTrend(history: ArrayDeque<Float>): SignalTrend {
        if (history.size < 4) return SignalTrend.UNKNOWN
        val list = history.toList()
        val recent = list.takeLast(2).average()
        val earlier = list.dropLast(2).takeLast(3).average()
        val delta = recent - earlier
        return when {
            delta >= 2.0 -> SignalTrend.APPROACHING
            delta <= -2.0 -> SignalTrend.MOVING_AWAY
            abs(delta) < 2.0 -> SignalTrend.STEADY
            else -> SignalTrend.UNKNOWN
        }
    }
}
