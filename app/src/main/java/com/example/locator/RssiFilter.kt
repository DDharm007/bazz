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
 * Median-Kalman Cascade Filter for indoor Bluetooth GATT/BLE RSSI.
 *
 * 1) A 5-sample sliding median rejects sudden 1–2 packet 2.4 GHz multipath dropouts completely
 *    before they can perturb the filter state.
 * 2) A 1D Scalar Kalman Filter with Hampel outlier damping smoothly tracks real walking changes
 *    without packet-to-packet distance or direction jitter.
 */
class RssiFilter(
    private val processNoiseQ: Float = 0.35f,
    private val measurementNoiseR: Float = 7.5f,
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

        // Stage 1: Sliding 5-sample median eliminates 1-2 packet indoor multipath bounces completely
        val sorted = rawWindow.sorted()
        val median = sorted[sorted.size / 2].toFloat()

        // Feed median once window has >= 3 samples so transient spikes never inject jitter,
        // while keeping instant response on the first 2 readings.
        val measurement = if (rawWindow.size >= 3) {
            0.75f * median + 0.25f * clamped.toFloat()
        } else {
            clamped.toFloat()
        }

        // Stage 2: Hampel spike guard + 1D Scalar Kalman update
        val spike = abs(clamped - median)
        val effectiveR = when {
            rawWindow.size >= 3 && spike > 10f -> measurementNoiseR * 5.0f
            rawWindow.size >= 3 && spike > 6f -> measurementNoiseR * 2.2f
            else -> measurementNoiseR
        }

        val nextX = if (estimateX == null) {
            errorCovarianceP = 4.0f
            measurement
        } else {
            // Predict
            val predictedP = errorCovarianceP + processNoiseQ
            // Update
            val kalmanGain = predictedP / (predictedP + effectiveR)
            val updatedX = estimateX!! + kalmanGain * (measurement - estimateX!!)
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
            delta >= 1.8 -> SignalTrend.APPROACHING
            delta <= -1.8 -> SignalTrend.MOVING_AWAY
            abs(delta) < 1.8 -> SignalTrend.STEADY
            else -> SignalTrend.UNKNOWN
        }
    }
}
