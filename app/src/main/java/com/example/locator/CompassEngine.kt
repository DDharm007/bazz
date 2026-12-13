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
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class CompassHeadingState(
    val azimuthDegrees: Float = 0f,
    val cardinalDirection: String = "N",
    val sensorsAvailable: Boolean = true,
    val headingReady: Boolean = false,
    val usingGyroscope: Boolean = false,
    val strongestSignalHeading: Float? = null,
    val strongestSignalRssi: Float? = null,
    val sweepCoveragePercent: Int = 0,
    val hasDirectionalLock: Boolean = false,
    val trackingHint: String = "Initializing sensors…"
)

/**
 * Pure, testable directional signal solver combining:
 * 1) Walking RSSI gradient (walking AWAY from earbuds -> arrow points 180° behind walking heading;
 *    walking TOWARD earbuds -> arrow points straight ahead along walking heading).
 * 2) Position-change automatic rebase (if you walk to a farther spot like a doorway where signal is
 *    lower, stale close-range RSSI peaks are automatically rebased so local body-shadowing sweep works).
 * 3) 12-wedge (30°) multi-sample body-shadowing peak lock with hysteresis so RF jitter doesn't cause
 *    random jumping.
 * 4) Strict guard: NEVER locks onto 0° (North) before a real sensor heading is initialized.
 */
class DirectionalSignalTracker {
    private val wedgeCount = 12
    private val wedgeRssi = FloatArray(wedgeCount) { Float.NaN }
    private val wedgeSamples = IntArray(wedgeCount) { 0 }
    private val wedgeLastMs = LongArray(wedgeCount) { 0L }

    private var lockedWedgeIndex: Int = -1
    var lockedPeakHeading: Float? = null
        private set
    var lockedPeakRssi: Float = -200f
        private set
    var trackingHint: String = "Turn slowly or walk a few steps"
        private set

    private data class TimedSample(val rssi: Float, val headingDeg: Float, val timeMs: Long, val wasMoving: Boolean)
    private val recentWindow = ArrayDeque<TimedSample>()
    private var lastMotionMs: Long = 0L

    fun onUserMotionDetected(nowMs: Long = System.currentTimeMillis()) {
        lastMotionMs = nowMs
    }

    fun reset() {
        for (i in 0 until wedgeCount) {
            wedgeRssi[i] = Float.NaN
            wedgeSamples[i] = 0
            wedgeLastMs[i] = 0L
        }
        recentWindow.clear()
        lockedWedgeIndex = -1
        lockedPeakHeading = null
        lockedPeakRssi = -200f
        trackingHint = "Turn slowly or walk a few steps"
    }

    /**
     * Feeds a new filtered RSSI reading at the phone's verified real world heading [headingDeg].
     * Returns updated (lockedPeakHeading, lockedPeakRssi, coveragePercent, trackingHint).
     */
    fun pushSample(
        filteredRssi: Float,
        headingDeg: Float,
        headingReady: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): TrackerSnapshot {
        // CRITICAL: Never lock onto default 0° North before the real compass/gyro sensor has reported!
        if (!headingReady) {
            return TrackerSnapshot(
                peakHeading = lockedPeakHeading,
                peakRssi = lockedPeakRssi.takeIf { it > -199f },
                coveragePercent = 0,
                hint = "Aligning compass & gyroscope…"
            )
        }

        val isMoving = (nowMs - lastMotionMs) <= 2_500L
        recentWindow.addLast(TimedSample(filteredRssi, headingDeg, nowMs, isMoving))
        while (recentWindow.isNotEmpty() && (nowMs - recentWindow.first().timeMs) > 6_000L) {
            recentWindow.removeFirst()
        }

        // STEP 1: Detect walking RSSI gradient (e.g. walking from earbuds toward the door!)
        if (recentWindow.size >= 5) {
            val oldest = recentWindow.first()
            val newest = recentWindow.last()
            val dt = newest.timeMs - oldest.timeMs
            val rssiDelta = newest.rssi - oldest.rssi
            val movingSamples = recentWindow.count { it.wasMoving }
            // Check whether user walked roughly in one steady direction (heading spread < 55°)
            val avgWalkHeading = newest.headingDeg
            val steadyDirection = recentWindow.takeLast(5).all {
                abs(CompassEngine.shortestSignedDelta(avgWalkHeading, it.headingDeg)) <= 55f
            }

            if (dt >= 1_200L && steadyDirection && (movingSamples >= 2 || abs(rssiDelta) >= 4.5f)) {
                if (rssiDelta <= -3.0f) {
                    // Signal dropped significantly while walking in avgWalkHeading -> earbuds are BEHIND us!
                    val backHeading = (avgWalkHeading + 180f) % 360f
                    rebaseForNewLocation(backHeading, newest.rssi, nowMs)
                    trackingHint = "Walking away — pointing back toward earbuds"
                } else if (rssiDelta >= 3.0f) {
                    // Signal rose significantly while walking in avgWalkHeading -> earbuds are STRAIGHT AHEAD!
                    rebaseForNewLocation(avgWalkHeading, newest.rssi, nowMs)
                    trackingHint = "Getting closer — earbuds ahead"
                }
            }
        }

        // STEP 2: Auto-rebase if phone moved to a much farther spot (e.g. door) where all recent
        // readings are >= 6 dBm weaker than the stale old peak, so old close-range RSSI never traps the arrow!
        if (lockedPeakHeading != null && recentWindow.size >= 8) {
            val recentSpanMs = recentWindow.last().timeMs - recentWindow.first().timeMs
            val recentMax = recentWindow.maxOf { it.rssi }
            if (recentSpanMs >= 3_500L && recentMax <= lockedPeakRssi - 6.0f) {
                // Rebase wedges to current position's signal level while preserving last known general direction
                for (i in 0 until wedgeCount) {
                    if (!wedgeRssi[i].isNaN() && wedgeRssi[i] > recentMax + 3.0f) {
                        wedgeRssi[i] = Float.NaN
                        wedgeSamples[i] = 0
                    }
                }
                lockedPeakRssi = recentMax
                trackingHint = "Moved farther — turn slowly to re-lock direction"
            }
        }

        // STEP 3: Update 12-wedge (30°) body-shadowing directional map at current location
        val wedge = (((headingDeg / 30f).roundToInt()) % wedgeCount + wedgeCount) % wedgeCount
        val prev = wedgeRssi[wedge]
        val isStale = (nowMs - wedgeLastMs[wedge]) > 25_000L
        val updatedRssi = if (prev.isNaN() || isStale) {
            wedgeSamples[wedge] = 1
            filteredRssi
        } else {
            wedgeSamples[wedge] = (wedgeSamples[wedge] + 1).coerceAtMost(20)
            0.40f * filteredRssi + 0.60f * prev
        }
        wedgeRssi[wedge] = updatedRssi
        wedgeLastMs[wedge] = nowMs

        if (lockedPeakHeading == null) {
            lockedWedgeIndex = wedge
            lockedPeakHeading = headingDeg
            lockedPeakRssi = updatedRssi
            trackingHint = "Turn slowly 360° to pinpoint strongest signal"
        } else if (wedge == lockedWedgeIndex) {
            // Facing the currently locked direction: refresh its signal level smoothly
            lockedPeakRssi = 0.35f * updatedRssi + 0.65f * lockedPeakRssi
            if (updatedRssi >= lockedPeakRssi - 0.5f) {
                val diff = CompassEngine.shortestSignedDelta(lockedPeakHeading!!, headingDeg)
                lockedPeakHeading = (lockedPeakHeading!! + diff * 0.18f + 360f) % 360f
            }
        } else {
            // Facing a different direction: switch lock when confirmed (>= 2 samples) and clearly stronger (+1.8 dBm)
            val confirmed = wedgeSamples[wedge] >= 2
            val clearlyStronger = updatedRssi >= (lockedPeakRssi + 1.8f)
            if (confirmed && clearlyStronger) {
                lockedWedgeIndex = wedge
                lockedPeakRssi = updatedRssi
                val center = (wedge * 30f) % 360f
                lockedPeakHeading = if (abs(CompassEngine.shortestSignedDelta(center, headingDeg)) <= 15f) headingDeg else center
                trackingHint = "Stronger signal locked"
            }
        }

        // If user faced the old locked wedge again and it's now weaker than another recently confirmed wedge
        if (lockedWedgeIndex >= 0 && wedge == lockedWedgeIndex && wedgeSamples[wedge] >= 2) {
            var bestOtherWedge = -1
            var bestOtherRssi = lockedPeakRssi + 2.5f
            for (i in 0 until wedgeCount) {
                if (i == lockedWedgeIndex) continue
                val v = wedgeRssi[i]
                if (!v.isNaN() && wedgeSamples[i] >= 2 && (nowMs - wedgeLastMs[i]) <= 20_000L && v > bestOtherRssi) {
                    bestOtherRssi = v
                    bestOtherWedge = i
                }
            }
            if (bestOtherWedge >= 0) {
                lockedWedgeIndex = bestOtherWedge
                lockedPeakRssi = bestOtherRssi
                lockedPeakHeading = (bestOtherWedge * 30f) % 360f
                trackingHint = "Updated to strongest direction"
            }
        }

        var covered = 0
        for (i in 0 until wedgeCount) {
            if (!wedgeRssi[i].isNaN() && (nowMs - wedgeLastMs[i]) <= 25_000L) covered++
        }
        val coveragePct = ((covered / wedgeCount.toFloat()) * 100f).roundToInt().coerceIn(8, 100)

        return TrackerSnapshot(
            peakHeading = lockedPeakHeading,
            peakRssi = lockedPeakRssi,
            coveragePercent = coveragePct,
            hint = trackingHint
        )
    }

    private fun rebaseForNewLocation(newTargetHeading: Float, currentRssi: Float, nowMs: Long) {
        for (i in 0 until wedgeCount) {
            wedgeRssi[i] = Float.NaN
            wedgeSamples[i] = 0
            wedgeLastMs[i] = 0L
        }
        val targetWedge = (((newTargetHeading / 30f).roundToInt()) % wedgeCount + wedgeCount) % wedgeCount
        lockedWedgeIndex = targetWedge
        lockedPeakHeading = newTargetHeading
        lockedPeakRssi = currentRssi
        wedgeRssi[targetWedge] = currentRssi
        wedgeSamples[targetWedge] = 2
        wedgeLastMs[targetWedge] = nowMs
    }

    data class TrackerSnapshot(
        val peakHeading: Float?,
        val peakRssi: Float?,
        val coveragePercent: Int,
        val hint: String
    )
}

/**
 * Tilt-invariant 60Hz Gyroscope + RotationVector heading engine paired with [DirectionalSignalTracker]
 * and real step / linear-acceleration walking detection.
 */
class CompassEngine(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gameRotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val linearAcceleration = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeo = false
    private val rotationMatrix = FloatArray(9)

    private var fusedAzimuthDeg: Float = 0f
    private var headingInitialized = false
    private var hasRotationMatrix = false
    private var lastGyroTimestampNs: Long = 0L
    private var isRunning = false

    private val tracker = DirectionalSignalTracker()

    private val _state = MutableStateFlow(
        CompassHeadingState(
            sensorsAvailable = rotationVector != null ||
                gameRotationVector != null ||
                gyroscope != null ||
                (accelerometer != null && magnetometer != null),
            headingReady = false,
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
        linearAcceleration?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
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

    fun recordRssiAtCurrentHeading(filteredRssi: Float, nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        val snap = tracker.pushSample(
            filteredRssi = filteredRssi,
            headingDeg = current.azimuthDegrees,
            headingReady = headingInitialized,
            nowMs = nowMs
        )
        _state.value = current.copy(
            strongestSignalHeading = snap.peakHeading,
            strongestSignalRssi = snap.peakRssi,
            sweepCoveragePercent = snap.coveragePercent,
            hasDirectionalLock = snap.peakHeading != null,
            trackingHint = snap.hint
        )
    }

    fun resetBestHeading() {
        tracker.reset()
        _state.value = _state.value.copy(
            strongestSignalHeading = null,
            strongestSignalRssi = null,
            sweepCoveragePercent = 0,
            hasDirectionalLock = false,
            trackingHint = "Turn slowly or walk a few steps"
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                val mag = sqrt(
                    event.values[0] * event.values[0] +
                        event.values[1] * event.values[1] +
                        event.values[2] * event.values[2]
                )
                // Walking cadence produces linear acceleration peaks > 1.35 m/s²
                if (mag >= 1.35f) {
                    tracker.onUserMotionDetected(System.currentTimeMillis())
                }
            }

            Sensor.TYPE_GYROSCOPE -> {
                val ts = event.timestamp
                if (lastGyroTimestampNs != 0L && headingInitialized) {
                    val dt = (ts - lastGyroTimestampNs) * 1e-9f
                    if (dt in 0.0001f..0.25f) {
                        val gx = event.values[0]
                        val gy = event.values[1]
                        val gz = event.values[2]
                        val omegaWorldUpRad = if (hasRotationMatrix) {
                            gx * rotationMatrix[6] + gy * rotationMatrix[7] + gz * rotationMatrix[8]
                        } else {
                            gz
                        }
                        val deltaDeg = Math.toDegrees((-omegaWorldUpRad * dt).toDouble()).toFloat()
                        fusedAzimuthDeg = (fusedAzimuthDeg + deltaDeg + 360f) % 360f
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
            cardinalDirection = toCardinal(deg),
            headingReady = headingInitialized
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun computeTiltInvariantAzimuth(r: FloatArray): Float? {
            if (r.size < 9) return null
            val east: Float
            val north: Float
            if (r[8] >= -0.15f) {
                east = r[1] - r[2]
                north = r[4] - r[5]
            } else {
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
