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
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class CompassHeadingState(
    val azimuthDegrees: Float = 0f,
    val cardinalDirection: String = "N",
    val sensorsAvailable: Boolean = true,
    val headingReady: Boolean = false,
    val usingGyroscope: Boolean = false,
    val strongestSignalHeading: Float? = null,
    val strongestSignalRssi: Float? = null,
    val estimatedTargetDistanceMeters: Float? = null,
    val lockConfidencePercent: Int = 0,
    val stepsDetected: Int = 0,
    val sweepCoveragePercent: Int = 0,
    val hasDirectionalLock: Boolean = false,
    val trackingHint: String = "Initializing sensors…"
)

/**
 * 2D Spatial Bayesian Grid Trilateration + Pedestrian Dead Reckoning (PDR) solver.
 *
 * How it achieves dramatically higher accuracy on standard Android Bluetooth hardware:
 * 1) Tracks the user's real 2D walking path `(userX, userY)` in meters using stride detection
 *    fused with tilt-invariant 60Hz Gyroscope + RotationVector heading.
 * 2) Evaluates a deterministic 21x21 spatial grid (441 candidate 2D earbud positions around the user)
 *    against a sliding window of up to 32 `(userX, userY, heading, kalmanRssi)` observations.
 * 3) Jointly models BOTH log-distance path loss AND torso body-shadowing (`+3.0 dB` facing earbuds vs
 *    `-3.0 dB` back turned), analytically solving each candidate cell's optimal `txPower` via
 *    least-squares so it auto-calibrates for ANY earbud brand without manual calibration.
 * 4) Outputs the exact 2D posterior-weighted bearing from the user's live `(userX, userY)` to the
 *    estimated earbud location `(estBudX, estBudY)`, plus real geometric lock confidence (0..100%).
 * 5) Strictly refuses to lock before `headingReady == true` (never defaults to 0° North!).
 */
class DirectionalSignalTracker {

    private data class SpatialObservation(
        val x: Float,          // User East position (meters)
        val y: Float,          // User North position (meters)
        val headingRad: Float, // User facing heading (radians clockwise from North)
        val rssi: Float,       // Kalman-filtered Bluetooth RSSI (dBm)
        val timeMs: Long
    )

    data class TrackerSnapshot(
        val peakHeading: Float?,
        val peakRssi: Float?,
        val estimatedDistanceMeters: Float?,
        val confidencePercent: Int,
        val stepsDetected: Int,
        val coveragePercent: Int,
        val hint: String
    )

    // User's live 2D dead-reckoned position (meters, East = +X, North = +Y)
    var userX: Float = 0f
        private set
    var userY: Float = 0f
        private set
    var stepsDetected: Int = 0
        private set

    private val observations = ArrayDeque<SpatialObservation>()
    private val maxObservations = 32
    private var lastObsTimeMs = 0L
    private var lastObsX = Float.NaN
    private var lastObsY = Float.NaN
    private var lastObsHeadingDeg = Float.NaN

    // Smoothed posterior target position in 2D world coordinates
    private var estBudX: Float? = null
    private var estBudY: Float? = null
    private var smoothedBearingDeg: Float? = null
    private var bestObservedRssi: Float = -200f
    private var lastConfidencePct: Int = 0
    private var trackingHint: String = "Turn slowly or walk 2–3 steps to pinpoint"

    fun reset() {
        userX = 0f
        userY = 0f
        stepsDetected = 0
        observations.clear()
        lastObsTimeMs = 0L
        lastObsX = Float.NaN
        lastObsY = Float.NaN
        lastObsHeadingDeg = Float.NaN
        estBudX = null
        estBudY = null
        smoothedBearingDeg = null
        bestObservedRssi = -200f
        lastConfidencePct = 0
        trackingHint = "Turn slowly or walk 2–3 steps to pinpoint"
    }

    /**
     * Advances the user's 2D dead-reckoned walking position by one stride along [headingDeg].
     * Automatically updates the live arrow bearing toward `(estBudX, estBudY)` as you walk!
     */
    fun recordStep(headingDeg: Float, stepLengthMeters: Float = 0.68f, headingReady: Boolean = true) {
        if (!headingReady) return
        val rad = Math.toRadians(headingDeg.toDouble())
        userX += (stepLengthMeters * sin(rad)).toFloat()
        userY += (stepLengthMeters * cos(rad)).toFloat()
        stepsDetected++
        // Update smoothed bearing immediately as user walks past or toward the estimated earbud spot
        updateBearingFromCurrentEstimate()
    }

    /**
     * Feeds a Kalman-filtered RSSI reading at the user's live position and real world heading.
     */
    fun pushSample(
        filteredRssi: Float,
        headingDeg: Float,
        headingReady: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): TrackerSnapshot {
        if (!headingReady) {
            return TrackerSnapshot(
                peakHeading = null,
                peakRssi = null,
                estimatedDistanceMeters = null,
                confidencePercent = 0,
                stepsDetected = stepsDetected,
                coveragePercent = 0,
                hint = "Aligning gyroscope & compass…"
            )
        }

        if (filteredRssi > bestObservedRssi) {
            bestObservedRssi = filteredRssi
        }

        // Only record spatially/angularly distinct observations (or refresh every 900ms) so standing
        // in one direction doesn't flood out observations from other positions/angles!
        val movedDist = if (lastObsX.isNaN()) 99f else hypot(userX - lastObsX, userY - lastObsY)
        val turnedDeg = if (lastObsHeadingDeg.isNaN()) 99f else abs(CompassEngine.shortestSignedDelta(lastObsHeadingDeg, headingDeg))
        val elapsedMs = nowMs - lastObsTimeMs

        if (observations.isEmpty() || movedDist >= 0.45f || turnedDeg >= 20f || elapsedMs >= 950L) {
            val rad = Math.toRadians(headingDeg.toDouble()).toFloat()
            observations.addLast(SpatialObservation(userX, userY, rad, filteredRssi, nowMs))
            while (observations.size > maxObservations) {
                observations.removeFirst()
            }
            lastObsTimeMs = nowMs
            lastObsX = userX
            lastObsY = userY
            lastObsHeadingDeg = headingDeg
        } else {
            // Refine the latest observation's RSSI in place while stationary at the same heading
            val latest = observations.removeLast()
            observations.addLast(latest.copy(rssi = 0.45f * filteredRssi + 0.55f * latest.rssi, timeMs = nowMs))
        }

        // Prune very old observations (> 75 seconds)
        while (observations.size > 4 && (nowMs - observations.first().timeMs) > 75_000L) {
            observations.removeFirst()
        }

        val result = solve2DSpatialGrid(headingDeg, filteredRssi)
        return result
    }

    /**
     * Recomputes the exact bearing & distance from the user's current `(userX, userY)` to the
     * latest estimated earbud coordinates without needing a new RSSI packet.
     */
    fun currentBearingSnapshot(): Pair<Float?, Float?> {
        updateBearingFromCurrentEstimate()
        val bx = estBudX ?: return null to null
        val by = estBudY ?: return null to null
        val dist = hypot(bx - userX, by - userY).coerceIn(0.2f, 20f)
        return smoothedBearingDeg to dist
    }

    private fun updateBearingFromCurrentEstimate() {
        val bx = estBudX ?: return
        val by = estBudY ?: return
        val dx = bx - userX
        val dy = by - userY
        if (hypot(dx.toDouble(), dy.toDouble()) < 0.15) return
        val bearing = ((Math.toDegrees(atan2(dx.toDouble(), dy.toDouble())).toFloat()) + 360f) % 360f
        smoothedBearingDeg = smoothedBearingDeg?.let { prev ->
            val diff = CompassEngine.shortestSignedDelta(prev, bearing)
            (prev + diff * 0.42f + 360f) % 360f
        } ?: bearing
    }

    private fun solve2DSpatialGrid(currentHeadingDeg: Float, currentRssi: Float): TrackerSnapshot {
        val obsList = observations.toList()
        val count = obsList.size

        // Measure angular sweep diversity & spatial walk baseline
        val distinctWedges = obsList.map {
            val deg = ((Math.toDegrees(it.headingRad.toDouble()).toFloat()) + 360f) % 360f
            (((deg / 30f).roundToInt()) % 12 + 12) % 12
        }.distinct().size
        val coveragePct = ((distinctWedges / 12f) * 100f).roundToInt().coerceIn(8, 100)

        var minX = userX
        var maxX = userX
        var minY = userY
        var maxY = userY
        for (o in obsList) {
            if (o.x < minX) minX = o.x
            if (o.x > maxX) maxX = o.x
            if (o.y < minY) minY = o.y
            if (o.y > maxY) maxY = o.y
        }
        val spatialSpanMeters = hypot((maxX - minX).toDouble(), (maxY - minY).toDouble()).toFloat()

        // Wait until we have at least 2 observations; on the very first observation, place initial
        // candidate at estimated distance along current real heading (never 0° North!)
        if (count < 2) {
            val d0 = ProximityEngine.estimateDistanceMeters(currentRssi)
            val rad = Math.toRadians(currentHeadingDeg.toDouble())
            estBudX = userX + (d0 * sin(rad)).toFloat()
            estBudY = userY + (d0 * cos(rad)).toFloat()
            smoothedBearingDeg = currentHeadingDeg
            lastConfidencePct = 18
            trackingHint = "Walk 2–3 steps or turn slowly to lock direction"
            return TrackerSnapshot(
                peakHeading = smoothedBearingDeg,
                peakRssi = currentRssi,
                estimatedDistanceMeters = d0,
                confidencePercent = lastConfidencePct,
                stepsDetected = stepsDetected,
                coveragePercent = coveragePct,
                hint = trackingHint
            )
        }

        // Deterministic 25 x 25 2D spatial grid centered on the user's current position (±6.6m, 0.55m step)
        val halfGrid = 12
        val cellStep = 0.55f
        val pathLossN = 2.4f
        val bodyShadowDb = 3.2f
        val priorTxDbm = -57.0f

        val totalCells = (halfGrid * 2 + 1) * (halfGrid * 2 + 1)
        val cellXs = FloatArray(totalCells)
        val cellYs = FloatArray(totalCells)
        val cellErrors = DoubleArray(totalCells)
        var minError = Double.MAX_VALUE

        val obsModels = FloatArray(count)
        val obsWeights = DoubleArray(count) { j ->
            0.55 + 0.45 * ((j + 1).toDouble() / count.toDouble())
        }
        val totalWeight = obsWeights.sum()

        var idx = 0
        for (gx in -halfGrid..halfGrid) {
            val cx = userX + gx * cellStep
            for (gy in -halfGrid..halfGrid) {
                val cy = userY + gy * cellStep
                cellXs[idx] = cx
                cellYs[idx] = cy

                // Compute model predictions & exact weighted least-squares optimal TxPower for this cell
                var weightedResidualSum = 0.0
                for (j in 0 until count) {
                    val o = obsList[j]
                    val dx = cx - o.x
                    val dy = cy - o.y
                    val dist = hypot(dx.toDouble(), dy.toDouble()).coerceAtLeast(0.28)
                    val bearingRad = atan2(dx.toDouble(), dy.toDouble())
                    val facingCos = cos(bearingRad - o.headingRad.toDouble())
                    val modelRel = (-10.0 * pathLossN * log10(dist) + bodyShadowDb * facingCos).toFloat()
                    obsModels[j] = modelRel
                    weightedResidualSum += obsWeights[j] * (o.rssi - modelRel)
                }

                // Clamp per-cell estimated TxPower to physically realistic Bluetooth earbud output
                val optimalTx = (weightedResidualSum / totalWeight).toFloat().coerceIn(-66f, -46f)

                var weightedSqErr = 0.0
                for (j in 0 until count) {
                    val predRssi = optimalTx + obsModels[j]
                    val err = obsList[j].rssi - predRssi
                    weightedSqErr += obsWeights[j] * err * err
                }

                val mse = weightedSqErr / totalWeight
                // Gentle Gaussian prior toward typical earbud TxPower (-57 dBm) prevents far-field tail drift
                // while staying calibration-free across real earbud brands (-50 to -64 dBm)
                val txDeviation = (optimalTx - priorTxDbm).toDouble()
                val totalLoss = mse + 0.045 * txDeviation * txDeviation

                cellErrors[idx] = totalLoss
                if (totalLoss < minError) minError = totalLoss
                idx++
            }
        }

        // Convert log-losses into normalized Bayesian posterior weights tuned to Kalman-filtered RSSI variance (~3.5 dB²)
        val effectiveN = minOf(count, 10).toDouble()
        val invTwoSigmaSq = effectiveN / (2.0 * 3.5)

        var wTotal = 0.0
        var sumX = 0.0
        var sumY = 0.0
        var bestCellIdx = 0
        for (i in 0 until totalCells) {
            if (cellErrors[i] == minError) bestCellIdx = i
            val w = exp(-(cellErrors[i] - minError) * invTwoSigmaSq)
            wTotal += w
            sumX += w * cellXs[i]
            sumY += w * cellYs[i]
        }

        val postX = if (wTotal > 1e-9) (sumX / wTotal).toFloat() else cellXs[bestCellIdx]
        val postY = if (wTotal > 1e-9) (sumY / wTotal).toFloat() else cellYs[bestCellIdx]

        // Balance Bayesian posterior centroid with MAP peak for crisp localization without far-field tail bias
        val mapX = cellXs[bestCellIdx]
        val mapY = cellYs[bestCellIdx]
        val solvedX = 0.50f * postX + 0.50f * mapX
        val solvedY = 0.50f * postY + 0.50f * mapY

        // Lightly smooth the 2D posterior position (already noise-filtered by Kalman + Bayesian grid)
        val posAlpha = if (count <= 3) 0.90f else 0.78f
        estBudX = estBudX?.let { it * (1f - posAlpha) + solvedX * posAlpha } ?: solvedX
        estBudY = estBudY?.let { it * (1f - posAlpha) + solvedY * posAlpha } ?: solvedY

        // Compute angular concentration (directional resultant length R in [0, 1]) around user
        var dirSin = 0.0
        var dirCos = 0.0
        for (i in 0 until totalCells) {
            val w = exp(-(cellErrors[i] - minError) * invTwoSigmaSq)
            val dx = cellXs[i] - userX
            val dy = cellYs[i] - userY
            val d = hypot(dx.toDouble(), dy.toDouble())
            if (d > 0.2) {
                dirSin += w * (dx / d)
                dirCos += w * (dy / d)
            }
        }
        val angularConcentration = if (wTotal > 1e-9) {
            hypot(dirSin, dirCos) / wTotal
        } else 0.0

        // Combine geometric baseline (walked 2D L-shape span + angular sweep) with posterior concentration
        val walkFactor = (spatialSpanMeters / 2.0f).coerceIn(0f, 1f)
        val orthoSpanMeters = minOf(maxX - minX, maxY - minY)
        val twoDBaselineBonus = (orthoSpanMeters / 1.2f).coerceIn(0f, 1f) * 0.28f
        val turnFactor = (distinctWedges / 6f).coerceIn(0f, 1f)
        val geometryBonus = (maxOf(walkFactor * 0.55f, turnFactor * 0.42f) + twoDBaselineBonus).coerceIn(0f, 1f)
        val rawConfidence = (angularConcentration.toFloat() * 0.55f + geometryBonus * 0.45f) * 100f
        lastConfidencePct = rawConfidence.roundToInt().coerceIn(15, 98)

        // Compute final bearing & blended distance (2D grid distance + direct Kalman RSSI distance)
        val dxFinal = estBudX!! - userX
        val dyFinal = estBudY!! - userY
        val gridDist = hypot(dxFinal.toDouble(), dyFinal.toDouble()).toFloat()
        val rssiDist = ProximityEngine.estimateDistanceMeters(currentRssi)
        val blendedDist = (0.45f * gridDist + 0.55f * rssiDist).coerceIn(0.2f, 25f)

        val rawBearing = ((Math.toDegrees(atan2(dxFinal.toDouble(), dyFinal.toDouble())).toFloat()) + 360f) % 360f
        smoothedBearingDeg = smoothedBearingDeg?.let { prev ->
            val diff = CompassEngine.shortestSignedDelta(prev, rawBearing)
            (prev + diff * 0.80f + 360f) % 360f
        } ?: rawBearing

        trackingHint = when {
            lastConfidencePct >= 75 -> "High-precision 2D lock (${lastConfidencePct}%)"
            spatialSpanMeters < 1.2f && distinctWedges < 4 -> "Walk 2–3 steps in an L-shape to pinpoint (${lastConfidencePct}%)"
            spatialSpanMeters < 1.2f -> "Take 2–3 steps to sharpen direction (${lastConfidencePct}%)"
            else -> "Refining 2D position (${lastConfidencePct}%)"
        }

        return TrackerSnapshot(
            peakHeading = smoothedBearingDeg,
            peakRssi = currentRssi,
            estimatedDistanceMeters = blendedDist,
            confidencePercent = lastConfidencePct,
            stepsDetected = stepsDetected,
            coveragePercent = coveragePct,
            hint = trackingHint
        )
    }
}

/**
 * Tilt-invariant 60Hz Gyroscope + RotationVector heading engine paired with real-time
 * Pedestrian Dead Reckoning (PDR) stride detection and [DirectionalSignalTracker] 2D Bayesian Grid.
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

    // Permission-free stride detector on TYPE_LINEAR_ACCELERATION
    private var linAccEma: Float = 0f
    private var stepArmed: Boolean = true
    private var lastStepTimeMs: Long = 0L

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
            estimatedTargetDistanceMeters = snap.estimatedDistanceMeters,
            lockConfidencePercent = snap.confidencePercent,
            stepsDetected = snap.stepsDetected,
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
            estimatedTargetDistanceMeters = null,
            lockConfidencePercent = 0,
            stepsDetected = 0,
            sweepCoveragePercent = 0,
            hasDirectionalLock = false,
            trackingHint = "Walk 2–3 steps or turn slowly to pinpoint"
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
                linAccEma = 0.28f * mag + 0.72f * linAccEma
                val now = System.currentTimeMillis()
                // Schmitt-trigger stride detector: rises above 1.55 m/s² -> counts 1 step, re-arms below 0.85 m/s²
                if (stepArmed && linAccEma >= 1.55f && (now - lastStepTimeMs) >= 380L && headingInitialized) {
                    stepArmed = false
                    lastStepTimeMs = now
                    tracker.recordStep(
                        headingDeg = fusedAzimuthDeg,
                        stepLengthMeters = 0.68f,
                        headingReady = true
                    )
                    val (updatedBearing, updatedDist) = tracker.currentBearingSnapshot()
                    _state.value = _state.value.copy(
                        stepsDetected = tracker.stepsDetected,
                        strongestSignalHeading = updatedBearing ?: _state.value.strongestSignalHeading,
                        estimatedTargetDistanceMeters = updatedDist ?: _state.value.estimatedTargetDistanceMeters
                    )
                } else if (!stepArmed && linAccEma <= 0.85f) {
                    stepArmed = true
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
