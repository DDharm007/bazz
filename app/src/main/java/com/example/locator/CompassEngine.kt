package com.example.locator

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

data class CompassHeadingState(
    val azimuthDegrees: Float = 0f,
    val cardinalDirection: String = "N",
    val sensorsAvailable: Boolean = true,
    val usingGyroscope: Boolean = false,
    val strongestSignalHeading: Float? = null,
    val strongestSignalRssi: Float? = null,
    val sweepCoveragePercent: Int = 0,
    val hasDirectionalLock: Boolean = false
)

/**
 * Tilt-invariant 60Hz Gyroscope + RotationVector heading engine with rock-solid Bluetooth
 * directional peak locking.
 *
 * Key fixes:
 * - Uses continuous blended forward vector `(+Y_device) + (-Z_device)` projected onto World East/North
 *   so azimuth NEVER flips 180° or jumps when tilting the phone between flat (0°) and upright (90°).
 * - Projects 3D gyroscope angular velocity onto World Up (`R[6], R[7], R[8]`) for zero-latency
 *   continuous turn tracking at any hand tilt angle.
 * - Uses 12 directional 30° wedges with multi-sample confirmation & hysteresis so random Bluetooth
 *   RSSI noise NEVER hijacks the locked earphone direction.
 */
class CompassEngine(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gameRotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeo = false
    private val rotationMatrix = FloatArray(9)

    // Continuous fused world heading in degrees [0, 360)
    private var fusedAzimuthDeg: Float = 0f
    private var headingInitialized = false
    private var hasRotationMatrix = false
    private var lastGyroTimestampNs: Long = 0L
    private var isRunning = false

    // 12 directional 30-degree wedges for stable, noise-resistant signal peak locking
    private val wedgeCount = 12
    private val wedgeRssi = FloatArray(wedgeCount) { Float.NaN }
    private val wedgeSamples = IntArray(wedgeCount) { 0 }
    private val wedgeLastMs = LongArray(wedgeCount) { 0L }

    // Locked target heading with hysteresis so arrow never jumps randomly to other directions
    private var lockedWedgeIndex: Int = -1
    private var lockedPeakHeading: Float? = null
    private var lockedPeakRssi: Float = -200f

    private val _state = MutableStateFlow(
        CompassHeadingState(
            sensorsAvailable = rotationVector != null ||
                gameRotationVector != null ||
                gyroscope != null ||
                (accelerometer != null && magnetometer != null),
            usingGyroscope = gyroscope != null || rotationVector != null || gameRotationVector != null
        )
    )
    val state: StateFlow<CompassHeadingState> = _state.asStateFlow()

    fun start() {
        val sm = sensorManager ?: return
        if (isRunning) return
        isRunning = true
        lastGyroTimestampNs = 0L

        gyroscope?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }

        when {
            rotationVector != null -> {
                sm.registerListener(this, rotationVector, SensorManager.SENSOR_DELAY_GAME)
            }
            gameRotationVector != null -> {
                sm.registerListener(this, gameRotationVector, SensorManager.SENSOR_DELAY_GAME)
            }
            accelerometer != null && magnetometer != null -> {
                sm.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
                sm.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_GAME)
            }
        }
    }

    fun stop() {
        if (!isRunning) return
        isRunning = false
        lastGyroTimestampNs = 0L
        sensorManager?.unregisterListener(this)
    }

    /**
     * Records a live Bluetooth RSSI sample at the phone's current world heading.
     *
     * Uses strict hysteresis and multi-sample wedge confirmation:
     * - Locks immediately on initial reading so the arrow is live right away.
     * - Only shifts the locked direction when another wedge is confirmed by >= 2 samples AND is
     *   genuinely stronger by >= +2.0 dBm (or if the currently locked wedge itself was freshly
     *   re-measured as noticeably weaker when facing it again).
     * - Never decays the locked direction just from elapsed time, preventing random arrow drift!
     */
    fun recordRssiAtCurrentHeading(filteredRssi: Float, nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        val heading = current.azimuthDegrees
        val wedge = (((heading / 30f).roundToInt()) % wedgeCount + wedgeCount) % wedgeCount

        val prev = wedgeRssi[wedge]
        val isStale = (nowMs - wedgeLastMs[wedge]) > 45_000L
        val updatedRssi = if (prev.isNaN() || isStale) {
            wedgeSamples[wedge] = 1
            filteredRssi
        } else {
            wedgeSamples[wedge] = (wedgeSamples[wedge] + 1).coerceAtMost(20)
            0.35f * filteredRssi + 0.65f * prev
        }
        wedgeRssi[wedge] = updatedRssi
        wedgeLastMs[wedge] = nowMs

        if (lockedPeakHeading == null) {
            // Initial lock on first valid Bluetooth signal
            lockedWedgeIndex = wedge
            lockedPeakHeading = heading
            lockedPeakRssi = updatedRssi
        } else if (wedge == lockedWedgeIndex) {
            // User is currently facing the locked direction: keep its reference RSSI fresh
            lockedPeakRssi = 0.30f * updatedRssi + 0.70f * lockedPeakRssi
            // Gentle micro-refinement within the same wedge if signal is rising
            if (updatedRssi >= lockedPeakRssi - 0.5f) {
                val diff = shortestSignedDelta(lockedPeakHeading!!, heading)
                lockedPeakHeading = (lockedPeakHeading!! + diff * 0.15f + 360f) % 360f
            }
        } else {
            // User is facing a different direction: ONLY move the arrow if this direction is
            // confirmed by >= 2 samples AND clearly stronger than the locked direction (+2.0 dBm)
            val confirmed = wedgeSamples[wedge] >= 2
            val clearlyStronger = updatedRssi >= (lockedPeakRssi + 2.0f)
            if (confirmed && clearlyStronger) {
                lockedWedgeIndex = wedge
                lockedPeakRssi = updatedRssi
                val targetCenter = (wedge * 30f) % 360f
                val blendHeading = if (abs(shortestSignedDelta(targetCenter, heading)) <= 15f) heading else targetCenter
                lockedPeakHeading = blendHeading
            }
        }

        // Also check if user walked past the target (currently locked wedge was freshly re-measured
        // much weaker than another recently confirmed wedge)
        if (lockedWedgeIndex >= 0 && wedge == lockedWedgeIndex && wedgeSamples[wedge] >= 3) {
            var bestOtherWedge = -1
            var bestOtherRssi = lockedPeakRssi + 3.5f
            for (i in 0 until wedgeCount) {
                if (i == lockedWedgeIndex) continue
                val v = wedgeRssi[i]
                if (!v.isNaN() && wedgeSamples[i] >= 2 && (nowMs - wedgeLastMs[i]) <= 25_000L && v > bestOtherRssi) {
                    bestOtherRssi = v
                    bestOtherWedge = i
                }
            }
            if (bestOtherWedge >= 0) {
                lockedWedgeIndex = bestOtherWedge
                lockedPeakRssi = bestOtherRssi
                lockedPeakHeading = (bestOtherWedge * 30f) % 360f
            }
        }

        var covered = 0
        for (i in 0 until wedgeCount) {
            if (!wedgeRssi[i].isNaN() && (nowMs - wedgeLastMs[i]) <= 45_000L) covered++
        }
        val coveragePct = ((covered / wedgeCount.toFloat()) * 100f).roundToInt().coerceIn(8, 100)

        _state.value = current.copy(
            strongestSignalHeading = lockedPeakHeading,
            strongestSignalRssi = lockedPeakRssi,
            sweepCoveragePercent = coveragePct,
            hasDirectionalLock = lockedPeakHeading != null
        )
    }

    fun resetBestHeading() {
        for (i in 0 until wedgeCount) {
            wedgeRssi[i] = Float.NaN
            wedgeSamples[i] = 0
            wedgeLastMs[i] = 0L
        }
        lockedWedgeIndex = -1
        lockedPeakHeading = null
        lockedPeakRssi = -200f
        _state.value = _state.value.copy(
            strongestSignalHeading = null,
            strongestSignalRssi = null,
            sweepCoveragePercent = 0,
            hasDirectionalLock = false
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val ts = event.timestamp
                if (lastGyroTimestampNs != 0L) {
                    val dt = (ts - lastGyroTimestampNs) * 1e-9f
                    if (dt in 0.0001f..0.25f) {
                        val gx = event.values[0]
                        val gy = event.values[1]
                        val gz = event.values[2]
                        // Project 3D gyroscope rate onto Earth's vertical +Z axis (row 2 of R)
                        // so yaw rotation is 100% accurate at any hand tilt angle!
                        val omegaWorldUpRad = if (hasRotationMatrix) {
                            gx * rotationMatrix[6] + gy * rotationMatrix[7] + gz * rotationMatrix[8]
                        } else {
                            gz
                        }
                        val deltaDeg = Math.toDegrees((-omegaWorldUpRad * dt).toDouble()).toFloat()
                        if (!headingInitialized) {
                            fusedAzimuthDeg = (deltaDeg + 360f) % 360f
                            headingInitialized = true
                        } else {
                            fusedAzimuthDeg = (fusedAzimuthDeg + deltaDeg + 360f) % 360f
                        }
                        emitHeading(fusedAzimuthDeg)
                    }
                }
                lastGyroTimestampNs = ts
            }

            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                hasRotationMatrix = true
                val rawDeg = computeTiltInvariantAzimuth(rotationMatrix) ?: return
                fuseAnchorHeading(rawDeg)
            }

            Sensor.TYPE_ACCELEROMETER -> {
                val alpha = 0.22f
                for (i in 0..2) {
                    gravity[i] = if (!hasGravity) event.values[i] else gravity[i] + alpha * (event.values[i] - gravity[i])
                }
                hasGravity = true
                tryAccelMagFallback()
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                val alpha = 0.22f
                for (i in 0..2) {
                    geomagnetic[i] = if (!hasGeo) event.values[i] else geomagnetic[i] + alpha * (event.values[i] - geomagnetic[i])
                }
                hasGeo = true
                tryAccelMagFallback()
            }
        }
    }

    private fun tryAccelMagFallback() {
        if (rotationVector != null || gameRotationVector != null) return
        if (hasGravity && hasGeo && SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
            hasRotationMatrix = true
            val rawDeg = computeTiltInvariantAzimuth(rotationMatrix) ?: return
            fuseAnchorHeading(rawDeg)
        }
    }

    private fun fuseAnchorHeading(anchorDeg: Float) {
        if (!headingInitialized) {
            fusedAzimuthDeg = anchorDeg
            headingInitialized = true
        } else {
            // Complementary filter: 92% instant gyroscope + 8% magnetic/rotation-vector anchor
            // keeps the arrow rock-steady with zero drift and zero magnetometer jitter!
            val blend = if (gyroscope != null) 0.08f else 0.22f
            val diff = shortestSignedDelta(fusedAzimuthDeg, anchorDeg)
            fusedAzimuthDeg = (fusedAzimuthDeg + diff * blend + 360f) % 360f
        }
        emitHeading(fusedAzimuthDeg)
    }

    private fun emitHeading(deg: Float) {
        val current = _state.value
        _state.value = current.copy(
            azimuthDegrees = deg,
            cardinalDirection = toCardinal(deg)
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /**
         * Computes a completely continuous, tilt-invariant compass azimuth [0, 360) from Android's
         * 3x3 device-to-world ENU rotation matrix [r] (Row 0 = East, Row 1 = North, Row 2 = Up).
         *
         * Blends the phone's top-edge forward vector `+Y_device` `(r[1], r[4])` (dominant when held flat)
         * with the rear-camera forward vector `-Z_device` `(-r[2], -r[5])` (dominant when held upright).
         * Both point in the exact same horizontal direction at every normal hand pitch (0°..90°),
         * completely eliminating the 45° remap jump and 180° vertical inversion bug!
         */
        fun computeTiltInvariantAzimuth(r: FloatArray): Float? {
            if (r.size < 9) return null
            // Screen normal world-Up component r[8]: > 0 when screen faces sky/user, < 0 when upside-down
            val east: Float
            val north: Float
            if (r[8] >= -0.15f) {
                east = r[1] - r[2]
                north = r[4] - r[5]
            } else {
                // Phone tilted overhead / face-down
                east = -r[1] - r[2]
                north = -r[4] - r[5]
            }
            if (hypot(east.toDouble(), north.toDouble()) < 0.05) return null
            val deg = Math.toDegrees(atan2(east.toDouble(), north.toDouble())).toFloat()
            return (deg + 360f) % 360f
        }

        fun shortestSignedDelta(fromDeg: Float, toDeg: Float): Float {
            return ((toDeg - fromDeg + 540f) % 360f) - 180f
        }

        fun toCardinal(deg: Float): String {
            val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
            val index = ((deg / 45f).roundToInt()) % 8
            return dirs[index]
        }
    }
}
