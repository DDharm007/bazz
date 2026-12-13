package com.example.locator

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class CompassHeadingState(
    val azimuthDegrees: Float = 0f,
    val cardinalDirection: String = "N",
    val sensorsAvailable: Boolean = true,
    val strongestSignalHeading: Float? = null,
    val strongestSignalRssi: Float? = null,
    val sweepCoveragePercent: Int = 0,
    val hasDirectionalLock: Boolean = false
)

/**
 * High-precision tilt-compensated compass using hardware-fused [Sensor.TYPE_ROTATION_VECTOR]
 * (with low-pass Accelerometer+Magnetometer fallback) plus a 36-sector time-decayed directional
 * Bluetooth signal heatmap so the Precision Finding arrow smoothly tracks the strongest direction
 * as you turn and walk.
 */
class CompassEngine(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeo = false
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    // Circular EMA state for jitter-free 0°/360° heading
    private var smoothedSin = 0f
    private var smoothedCos = 1f
    private var headingInitialized = false

    // 36 directional 10-degree bins storing (emaRssi, lastSampleTimeMs)
    private val sectorCount = 36
    private val sectorRssi = FloatArray(sectorCount) { Float.NaN }
    private val sectorTimeMs = LongArray(sectorCount) { 0L }

    private val _state = MutableStateFlow(
        CompassHeadingState(
            sensorsAvailable = rotationVector != null || (accelerometer != null && magnetometer != null)
        )
    )
    val state: StateFlow<CompassHeadingState> = _state.asStateFlow()

    fun start() {
        val sm = sensorManager ?: return
        if (rotationVector != null) {
            sm.registerListener(this, rotationVector, SensorManager.SENSOR_DELAY_GAME)
        } else if (accelerometer != null && magnetometer != null) {
            sm.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
            sm.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    /**
     * Records a live Bluetooth RSSI sample at the phone's current compass heading into a 36-sector
     * time-decayed angular map, then computes the circular weighted peak bearing.
     */
    fun recordRssiAtCurrentHeading(filteredRssi: Float, nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        val bin = (((current.azimuthDegrees / 10f).roundToInt()) % sectorCount + sectorCount) % sectorCount

        // Update current 10-degree bin with EMA + softly blend neighboring bins for smoothness
        val prev = sectorRssi[bin]
        val updated = if (prev.isNaN() || (nowMs - sectorTimeMs[bin]) > 20_000L) {
            filteredRssi
        } else {
            0.45f * filteredRssi + 0.55f * prev
        }
        sectorRssi[bin] = updated
        sectorTimeMs[bin] = nowMs

        // Expire stale bins (> 28 seconds old) and collect fresh sectors
        var bestRssi = -200f
        var worstRssi = 0f
        var activeBins = 0
        val freshBins = mutableListOf<Pair<Int, Float>>()

        for (i in 0 until sectorCount) {
            val v = sectorRssi[i]
            val age = nowMs - sectorTimeMs[i]
            if (!v.isNaN() && age <= 28_000L) {
                // Slight recency decay (-0.15 dB/sec) so fresh stronger readings win as user walks
                val effective = v - (age / 1000f) * 0.12f
                freshBins.add(i to effective)
                activeBins++
                if (effective > bestRssi) bestRssi = effective
                if (effective < worstRssi) worstRssi = effective
            } else if (!v.isNaN()) {
                sectorRssi[i] = Float.NaN
            }
        }

        if (freshBins.isEmpty()) return

        // Weighted circular average heavily favoring the strongest sectors (within 6 dB of peak)
        var sumSin = 0.0
        var sumCos = 0.0
        for ((idx, rssiVal) in freshBins) {
            val deltaFromBest = bestRssi - rssiVal
            if (deltaFromBest <= 6.5f) {
                val weight = (7.0 - deltaFromBest).let { it * it }
                val rad = Math.toRadians(idx * 10.0)
                sumSin += sin(rad) * weight
                sumCos += cos(rad) * weight
            }
        }

        val peakDeg = if (sumSin != 0.0 || sumCos != 0.0) {
            ((Math.toDegrees(atan2(sumSin, sumCos)).toFloat()) + 360f) % 360f
        } else {
            current.azimuthDegrees
        }

        // Coverage across 12 coarse 30-degree wedges
        val coveredWedges = freshBins.map { it.first / 3 }.distinct().size
        val coveragePct = ((coveredWedges / 12f) * 100f).roundToInt().coerceIn(0, 100)
        val hasGradient = (bestRssi - worstRssi) >= 2.0f || activeBins >= 3

        _state.value = current.copy(
            strongestSignalHeading = peakDeg,
            strongestSignalRssi = bestRssi,
            sweepCoveragePercent = coveragePct,
            hasDirectionalLock = hasGradient
        )
    }

    fun resetBestHeading() {
        for (i in 0 until sectorCount) {
            sectorRssi[i] = Float.NaN
            sectorTimeMs[i] = 0L
        }
        _state.value = _state.value.copy(
            strongestSignalHeading = null,
            strongestSignalRssi = null,
            sweepCoveragePercent = 0,
            hasDirectionalLock = false
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        var rawAzimuthDeg: Float? = null

        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                rawAzimuthDeg = (Math.toDegrees(orientationAngles[0].toDouble()).toFloat() + 360f) % 360f
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val alpha = 0.22f
                for (i in 0..2) {
                    gravity[i] = if (!hasGravity) event.values[i] else gravity[i] + alpha * (event.values[i] - gravity[i])
                }
                hasGravity = true
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val alpha = 0.22f
                for (i in 0..2) {
                    geomagnetic[i] = if (!hasGeo) event.values[i] else geomagnetic[i] + alpha * (event.values[i] - geomagnetic[i])
                }
                hasGeo = true
            }
        }

        if (rawAzimuthDeg == null && hasGravity && hasGeo) {
            if (SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                rawAzimuthDeg = (Math.toDegrees(orientationAngles[0].toDouble()).toFloat() + 360f) % 360f
            }
        }

        val raw = rawAzimuthDeg ?: return
        val rad = Math.toRadians(raw.toDouble())
        val s = sin(rad).toFloat()
        val c = cos(rad).toFloat()

        if (!headingInitialized) {
            smoothedSin = s
            smoothedCos = c
            headingInitialized = true
        } else {
            val smoothAlpha = 0.20f
            smoothedSin += smoothAlpha * (s - smoothedSin)
            smoothedCos += smoothAlpha * (c - smoothedCos)
        }

        val smoothedDeg = ((Math.toDegrees(atan2(smoothedSin.toDouble(), smoothedCos.toDouble())).toFloat()) + 360f) % 360f
        _state.value = _state.value.copy(
            azimuthDegrees = smoothedDeg,
            cardinalDirection = toCardinal(smoothedDeg)
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun toCardinal(deg: Float): String {
            val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
            val index = ((deg / 45f).roundToInt()) % 8
            return dirs[index]
        }
    }
}
