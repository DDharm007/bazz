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
    val usingGyroscope: Boolean = false,
    val strongestSignalHeading: Float? = null,
    val strongestSignalRssi: Float? = null,
    val sweepCoveragePercent: Int = 0,
    val hasDirectionalLock: Boolean = false
)

/**
 * Real-time 60Hz+ Gyroscope + Magnetometer/RotationVector sensor fusion engine.
 *
 * Uses [Sensor.TYPE_GYROSCOPE] for zero-latency, continuous wrist-rotation tracking combined with
 * [Sensor.TYPE_ROTATION_VECTOR] (or [Sensor.TYPE_GAME_ROTATION_VECTOR] / Accel+Mag fallback) so
 * the Precision Finding arrow responds instantaneously as you turn your phone and stays locked to
 * the world direction where the strongest Bluetooth earphone signal was detected.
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
    private val remappedMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    // Continuous fused world heading in degrees [0, 360)
    private var fusedAzimuthDeg: Float = 0f
    private var headingInitialized = false
    private var hasRotationMatrix = false
    private var lastGyroTimestampNs: Long = 0L
    private var isRunning = false

    // 36 directional 10-degree bins storing (emaRssi, lastSampleTimeMs)
    private val sectorCount = 36
    private val sectorRssi = FloatArray(sectorCount) { Float.NaN }
    private val sectorTimeMs = LongArray(sectorCount) { 0L }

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

        // Register Gyroscope at GAME rate (~50-100 Hz) for ultra-responsive continuous turn tracking
        gyroscope?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }

        // Register primary orientation anchor (true compass heading or game rotation vector)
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
     * Immediately locks an initial signal-peak direction on the VERY FIRST valid reading so the
     * Apple-style arrow appears right away, then continuously refines the peak bearing as you
     * turn or walk toward stronger signal sectors.
     */
    fun recordRssiAtCurrentHeading(filteredRssi: Float, nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        val heading = current.azimuthDegrees
        val bin = (((heading / 10f).roundToInt()) % sectorCount + sectorCount) % sectorCount

        val prev = sectorRssi[bin]
        val updated = if (prev.isNaN() || (nowMs - sectorTimeMs[bin]) > 30_000L) {
            filteredRssi
        } else {
            0.40f * filteredRssi + 0.60f * prev
        }
        sectorRssi[bin] = updated
        sectorTimeMs[bin] = nowMs

        // Expire stale sectors (> 40 seconds old) so the peak dynamically follows you as you walk
        var bestRssi = -200f
        val freshBins = mutableListOf<Pair<Int, Float>>()

        for (i in 0 until sectorCount) {
            val v = sectorRssi[i]
            val age = nowMs - sectorTimeMs[i]
            if (!v.isNaN() && age <= 40_000L) {
                // Very gentle recency decay (-0.06 dB/sec) so newer stronger spots naturally take over
                val effective = v - (age / 1000f) * 0.06f
                freshBins.add(i to effective)
                if (effective > bestRssi) bestRssi = effective
            } else if (!v.isNaN()) {
                sectorRssi[i] = Float.NaN
            }
        }

        if (freshBins.isEmpty()) return

        // If only 1 sector has been sampled so far, immediately lock to exact current heading
        val peakDeg = if (freshBins.size == 1) {
            heading
        } else {
            // Circular weighted centroid of the strongest sectors (within 5 dB of peak)
            var sumSin = 0.0
            var sumCos = 0.0
            for ((idx, rssiVal) in freshBins) {
                val deltaFromBest = bestRssi - rssiVal
                if (deltaFromBest <= 5.5f) {
                    val weight = (6.0 - deltaFromBest).let { it * it }
                    val rad = Math.toRadians(idx * 10.0)
                    sumSin += sin(rad) * weight
                    sumCos += cos(rad) * weight
                }
            }
            if (sumSin != 0.0 || sumCos != 0.0) {
                ((Math.toDegrees(atan2(sumSin, sumCos)).toFloat()) + 360f) % 360f
            } else {
                heading
            }
        }

        // Smoothly slew strongestSignalHeading so the arrow never teleports jarringly
        val prevPeak = current.strongestSignalHeading
        val smoothPeak = if (prevPeak == null) {
            peakDeg
        } else {
            val diff = shortestSignedDelta(prevPeak, peakDeg)
            (prevPeak + diff * 0.35f + 360f) % 360f
        }

        val coveredWedges = freshBins.map { it.first / 3 }.distinct().size
        val coveragePct = ((coveredWedges / 12f) * 100f).roundToInt().coerceIn(8, 100)

        _state.value = current.copy(
            strongestSignalHeading = smoothPeak,
            strongestSignalRssi = bestRssi,
            sweepCoveragePercent = coveragePct,
            hasDirectionalLock = true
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
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val ts = event.timestamp
                if (lastGyroTimestampNs != 0L) {
                    val dt = (ts - lastGyroTimestampNs) * 1e-9f
                    if (dt in 0.0001f..0.25f) {
                        val gx = event.values[0]
                        val gy = event.values[1]
                        val gz = event.values[2]
                        // Project 3D gyroscope rate onto Earth's vertical +Z axis (row 2 of rotationMatrix)
                        // so yaw rotation works identically whether phone is flat, tilted 45°, or upright!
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
                // Remap coordinates if phone is held upright (> 45° pitch) so compass heading stays accurate
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                val pitchRad = orientationAngles[1]
                val azimuthRad = if (kotlin.math.abs(pitchRad) > 0.78f) {
                    SensorManager.remapCoordinateSystem(
                        rotationMatrix,
                        SensorManager.AXIS_X,
                        SensorManager.AXIS_Z,
                        remappedMatrix
                    )
                    SensorManager.getOrientation(remappedMatrix, orientationAngles)
                    orientationAngles[0]
                } else {
                    orientationAngles[0]
                }
                val rawDeg = (Math.toDegrees(azimuthRad.toDouble()).toFloat() + 360f) % 360f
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
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            val rawDeg = (Math.toDegrees(orientationAngles[0].toDouble()).toFloat() + 360f) % 360f
            fuseAnchorHeading(rawDeg)
        }
    }

    private fun fuseAnchorHeading(anchorDeg: Float) {
        if (!headingInitialized) {
            fusedAzimuthDeg = anchorDeg
            headingInitialized = true
        } else {
            // Complementary filter: when gyroscope is active, anchor corrects drift gently (14%);
            // without gyro, blend smoothly (24%) for low jitter.
            val blend = if (gyroscope != null) 0.14f else 0.24f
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
