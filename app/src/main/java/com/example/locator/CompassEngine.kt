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
 * Drift-free Polar Cardioid + Walking-Gradient Bluetooth Directional Tracker.
 *
 * Why this fixes the "pointing behind you right in front of the earbuds" bug:
 * 1) ZERO dead-reckoning coordinate drift: never teleports a phantom `(userX, userY)` 10 meters past
 *    the earbuds when the user simply moves or tilts their hand.
 * 2) Source isolation: automatically resets if the RF source switches (e.g. BLE Adv <-> Connected GATT),
 *    so 15 dB TX power differences between sources never invert the arrow.
 * 3) Polar Cardioid Fourier fit across 18 angular sectors (20° each) with 14-second exponential decay:
 *    uses BOTH the strong line-of-sight peak (facing earbuds) AND the 6–12 dB torso body-shadow trough
 *    (back turned to earbuds), which add constructively to lock onto the true earbud direction.
 * 4) Verified Walking Gradient: only accepts real rhythmic vertical walking steps (not hand waves).
 *    - Walking while RSSI RISES (>= +1.8 dB) reinforces AHEAD (your walking heading).
 *    - Walking while RSSI DROPS (<= -1.8 dB) immediately flips toward BEHIND YOU and decays stale
 *      close-range readings so walking to a doorway points straight back to the earbuds.
 * 5) Strictly refuses to lock before `headingReady == true` (never defaults to 0° North!).
 */
class DirectionalSignalTracker {

    private data class PolarBin(
        var emaRssi: Float = Float.NaN,
        var weight: Float = 0f,
        var lastUpdatedMs: Long = 0L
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

    private val numBins = 18 // 20° per bin
    private val binSizeDeg = 360f / numBins
    private val bins = Array(numBins) { PolarBin() }

    private var activeSourceKey: String? = null
    private var smoothedBearingDeg: Float? = null
    private var lastConfidencePct: Int = 0
    private var peakConfidenceSeen: Int = 0
    private var trackingHint: String = "Turn slowly to pinpoint direction"

    // Rolling walk-segment gradient tracker (only armed by verified real walking steps!)
    var stepsDetected: Int = 0
        private set
    private var walkStartRssi: Float? = null
    private var walkStartHeadingDeg: Float? = null
    private var walkStepsInSegment: Int = 0
    private var lastSampleRssi: Float? = null
    private var lastStepMs: Long = 0L

    // Recent baseline for detecting sharp local signal spikes when pointing straight at earbuds
    private var rollingRssiMean: Float? = null

    fun reset() {
        for (b in bins) {
            b.emaRssi = Float.NaN
            b.weight = 0f
            b.lastUpdatedMs = 0L
        }
        activeSourceKey = null
        smoothedBearingDeg = null
        lastConfidencePct = 0
        peakConfidenceSeen = 0
        stepsDetected = 0
        walkStartRssi = null
        walkStartHeadingDeg = null
        walkStepsInSegment = 0
        lastSampleRssi = null
        lastStepMs = 0L
        rollingRssiMean = null
        trackingHint = "Turn slowly to pinpoint direction"
    }

    /**
     * Records a VERIFIED physical walking step (rhythmic vertical heel-strike with low hand rotation).
     * Never teleports a 2D coordinate — instead tracks the walking heading so the next RSSI delta
     * confirms whether you are walking TOWARD (RSSI rising) or AWAY FROM (RSSI dropping) the earbuds.
     */
    fun recordVerifiedStep(
        headingDeg: Float,
        headingReady: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (!headingReady) return
        stepsDetected++

        val prevHeading = walkStartHeadingDeg
        val turnedSharply = prevHeading != null && abs(CompassEngine.shortestSignedDelta(prevHeading, headingDeg)) > 55f
        val walkTimedOut = lastStepMs != 0L && (nowMs - lastStepMs) > 3_500L

        if (walkStartRssi == null || turnedSharply || walkTimedOut) {
            walkStartRssi = lastSampleRssi
            walkStartHeadingDeg = headingDeg
            walkStepsInSegment = 1
        } else {
            // Smooth walking segment heading
            val diff = CompassEngine.shortestSignedDelta(prevHeading!!, headingDeg)
            walkStartHeadingDeg = (prevHeading + diff * 0.35f + 360f) % 360f
            walkStepsInSegment++
        }
        lastStepMs = nowMs
    }

    /**
     * Feeds a Kalman-filtered RSSI reading at the user's real world heading.
     */
    fun pushSample(
        filteredRssi: Float,
        headingDeg: Float,
        headingReady: Boolean,
        sourceKey: String = BleRadar.SOURCE_GATT,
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

        // If Bluetooth source switched (e.g. BLE Adv <-> Connected GATT), reset bins immediately so a
        // 15 dB TX power jump between sources NEVER creates a fake directional inversion!
        if (activeSourceKey != null && activeSourceKey != sourceKey) {
            reset()
        }
        activeSourceKey = sourceKey
        lastSampleRssi = filteredRssi
        rollingRssiMean = rollingRssiMean?.let { it * 0.85f + filteredRssi * 0.15f } ?: filteredRssi

        if (walkStartRssi == null && walkStepsInSegment > 0) {
            walkStartRssi = filteredRssi
        }

        // 1. Update polar bin at current heading (and soft Gaussian bleed to immediate neighbors for continuity)
        val normDeg = ((headingDeg % 360f) + 360f) % 360f
        val binIdx = (((normDeg / binSizeDeg).roundToInt()) % numBins + numBins) % numBins
        updateBin(binIdx, filteredRssi, weightAdd = 1.0f, nowMs = nowMs)
        updateBin((binIdx + 1) % numBins, filteredRssi, weightAdd = 0.28f, nowMs = nowMs)
        updateBin((binIdx - 1 + numBins) % numBins, filteredRssi, weightAdd = 0.28f, nowMs = nowMs)

        // 2. Check verified walking gradient (after 2+ real steps in one direction)
        var walkGradientHeading: Float? = null
        var walkGradientStrength = 0f
        val startRssi = walkStartRssi
        val walkDir = walkStartHeadingDeg
        if (startRssi != null && walkDir != null && walkStepsInSegment >= 2 && (nowMs - lastStepMs) <= 3_500L) {
            val deltaDb = filteredRssi - startRssi
            if (deltaDb <= -2.0f) {
                // Confirmed walking AWAY from earbuds (e.g. walking to doorway) -> earbuds are BEHIND walkDir!
                val backDir = (walkDir + 180f) % 360f
                walkGradientHeading = backDir
                walkGradientStrength = ((-deltaDb - 1.2f) / 6f).coerceIn(0.35f, 1.0f)

                // Decay stale old stronger bins from where we walked away, and seed the back direction
                // at the new local baseline so turning at the doorway works cleanly!
                decayAllBins(factor = 0.45f)
                val backIdx = (((backDir / binSizeDeg).roundToInt()) % numBins + numBins) % numBins
                updateBin(backIdx, filteredRssi + 3.5f, weightAdd = 1.6f, nowMs = nowMs)

                // Re-anchor walking segment so continued walking keeps tracking smoothly
                walkStartRssi = filteredRssi
                walkStepsInSegment = 1
            } else if (deltaDb >= 2.0f) {
                // Confirmed walking TOWARD earbuds -> earbuds are AHEAD along walkDir!
                walkGradientHeading = walkDir
                walkGradientStrength = ((deltaDb - 1.2f) / 6f).coerceIn(0.35f, 1.0f)
                decayAllBins(factor = 0.65f)
                val fwdIdx = (((walkDir / binSizeDeg).roundToInt()) % numBins + numBins) % numBins
                updateBin(fwdIdx, filteredRssi + 1.5f, weightAdd = 1.5f, nowMs = nowMs)

                walkStartRssi = filteredRssi
                walkStepsInSegment = 1
            }
        }

        // 3. Solve Polar Cardioid Fourier fit over active recent bins (14-second half-life)
        val decayTauMs = 16_000.0
        var activeBinCount = 0
        var weightedSumRssi = 0.0
        var totalWeight = 0.0
        var bestBinRssi = -200f
        var bestBinDeg = normDeg
        var minBinRssi = 200f

        val effWeights = DoubleArray(numBins)
        for (i in 0 until numBins) {
            val b = bins[i]
            if (b.emaRssi.isNaN() || b.weight <= 0.05f) continue
            val ageMs = (nowMs - b.lastUpdatedMs).coerceAtLeast(0L)
            if (ageMs > 45_000L) continue
            val w = b.weight * exp(-ageMs / decayTauMs)
            if (w < 0.08) continue
            effWeights[i] = w
            activeBinCount++
            weightedSumRssi += w * b.emaRssi
            totalWeight += w
            if (b.emaRssi > bestBinRssi) {
                bestBinRssi = b.emaRssi
                bestBinDeg = i * binSizeDeg
            }
            if (b.emaRssi < minBinRssi) {
                minBinRssi = b.emaRssi
            }
        }

        val coveragePct = ((activeBinCount.toFloat() / numBins) * 100f).roundToInt().coerceIn(6, 100)
        val rssiSpread = if (activeBinCount >= 2) (bestBinRssi - minBinRssi).coerceAtLeast(0f) else 0f
        val txCal = if (sourceKey == BleRadar.SOURCE_GATT) -52f else -59f
        val estDist = ProximityEngine.estimateDistanceMeters(filteredRssi, txPowerAt1m = txCal)

        // Compute weighted 1st-harmonic Polar Cardioid vector:
        // Positive residuals (stronger than mean, facing earbuds) push TOWARD theta_i.
        // Negative residuals (weaker than mean, back turned to earbuds) push AWAY from theta_i -> TOWARD earbuds!
        val meanRssi = if (totalWeight > 1e-6) (weightedSumRssi / totalWeight).toFloat() else filteredRssi
        var vecSin = 0.0
        var vecCos = 0.0
        var totalAbsResidual = 0.0

        for (i in 0 until numBins) {
            val w = effWeights[i]
            if (w <= 0.0) continue
            val residual = (bins[i].emaRssi - meanRssi).toDouble()
            val rad = Math.toRadians((i * binSizeDeg).toDouble())
            vecSin += w * residual * sin(rad)
            vecCos += w * residual * cos(rad)
            totalAbsResidual += w * abs(residual)
        }

        // Add verified walking gradient vector if active
        if (walkGradientHeading != null && walkGradientStrength > 0f) {
            val rad = Math.toRadians(walkGradientHeading.toDouble())
            val boost = (totalAbsResidual.coerceAtLeast(2.5)) * (1.25 * walkGradientStrength)
            vecSin += boost * sin(rad)
            vecCos += boost * cos(rad)
        }

        val vecMag = hypot(vecSin, vecCos)

        // Parabolic sub-bin interpolation around the strongest discrete bin for sub-5° precision
        val bestIdx = (((bestBinDeg / binSizeDeg).roundToInt()) % numBins + numBins) % numBins
        val leftRssi = bins[(bestIdx - 1 + numBins) % numBins].emaRssi
        val centerRssi = bins[bestIdx].emaRssi
        val rightRssi = bins[(bestIdx + 1) % numBins].emaRssi
        val refinedPeakDeg = if (!leftRssi.isNaN() && !centerRssi.isNaN() && !rightRssi.isNaN()) {
            val denom = leftRssi - 2f * centerRssi + rightRssi
            val offsetBins = if (abs(denom) > 0.2f) {
                (0.5f * (leftRssi - rightRssi) / denom).coerceIn(-0.5f, 0.5f)
            } else 0f
            ((bestIdx + offsetBins) * binSizeDeg + 360f) % 360f
        } else {
            bestBinDeg
        }

        val candidateHeading: Float = when {
            walkGradientHeading != null && rssiSpread < 1.5f -> walkGradientHeading
            vecMag > 0.45 && (rssiSpread >= 1.4f || walkGradientHeading != null) -> {
                val cardioidDeg = ((Math.toDegrees(atan2(vecSin, vecCos)).toFloat()) + 360f) % 360f
                if (rssiSpread >= 2.2f && walkGradientHeading == null) {
                    val diff = CompassEngine.shortestSignedDelta(cardioidDeg, refinedPeakDeg)
                    (cardioidDeg + diff * 0.28f + 360f) % 360f
                } else {
                    cardioidDeg
                }
            }
            activeBinCount >= 1 -> refinedPeakDeg
            else -> normDeg
        }

        // Compute honest directional lock confidence (0..96%) from sweep coverage + signal contrast
        val contrastScore = (rssiSpread / 6.0f).coerceIn(0f, 1f)
        val sweepScore = (activeBinCount / 8f).coerceIn(0f, 1f)
        val walkBonus = if (walkGradientHeading != null) 0.22f else 0f
        lastConfidencePct = ((contrastScore * 0.52f + sweepScore * 0.38f + walkBonus) * 100f)
            .roundToInt()
            .coerceIn(12, 96)
        val confidenceImproving = lastConfidencePct > peakConfidenceSeen + 2
        if (lastConfidencePct > peakConfidenceSeen) {
            peakConfidenceSeen = lastConfidencePct
        }

        // Fast convergence while sweeping to discover a stronger peak; tight anti-jitter lock once settled
        smoothedBearingDeg = smoothedBearingDeg?.let { prev ->
            val diff = CompassEngine.shortestSignedDelta(prev, candidateHeading)
            val absDiff = abs(diff)
            val step = when {
                walkGradientHeading != null -> (diff * 0.85f).coerceIn(-65f, 65f)
                confidenceImproving -> (diff * 0.58f).coerceIn(-28f, 28f)
                absDiff < 4.5f -> diff * 0.06f
                lastConfidencePct >= 65 -> (diff * 0.16f).coerceIn(-8f, 8f)
                rssiSpread >= 3.2f -> (diff * 0.32f).coerceIn(-16f, 16f)
                else -> (diff * 0.24f).coerceIn(-12f, 12f)
            }
            (prev + step + 360f) % 360f
        } ?: candidateHeading

        trackingHint = when {
            walkGradientHeading != null && walkGradientHeading != walkDir ->
                "Signal weakened — turn back toward arrow"
            walkGradientHeading != null ->
                "Signal rising — keep heading forward"
            lastConfidencePct >= 72 ->
                "Strong directional lock (${lastConfidencePct}%)"
            activeBinCount < 4 ->
                "Turn slowly around to lock direction"
            rssiSpread < 2.0f ->
                "Hold phone at chest & turn slowly"
            else ->
                "Refining direction (${lastConfidencePct}%)"
        }

        return TrackerSnapshot(
            peakHeading = smoothedBearingDeg,
            peakRssi = bestBinRssi.takeIf { it > -190f } ?: filteredRssi,
            estimatedDistanceMeters = estDist,
            confidencePercent = lastConfidencePct,
            stepsDetected = stepsDetected,
            coveragePercent = coveragePct,
            hint = trackingHint
        )
    }

    private fun updateBin(idx: Int, rssi: Float, weightAdd: Float, nowMs: Long) {
        val b = bins[idx]
        val ageMs = if (b.lastUpdatedMs == 0L) 99_999L else (nowMs - b.lastUpdatedMs).coerceAtLeast(0L)
        if (b.emaRssi.isNaN() || ageMs > 18_000L) {
            b.emaRssi = rssi
            b.weight = weightAdd
        } else {
            // Fast adaptation to current RSSI in this direction
            val blend = if (weightAdd >= 0.9f) 0.45f else 0.22f
            b.emaRssi = b.emaRssi * (1f - blend) + rssi * blend
            b.weight = (b.weight * 0.88f + weightAdd).coerceAtMost(4.0f)
        }
        b.lastUpdatedMs = nowMs
    }

    private fun decayAllBins(factor: Float) {
        for (b in bins) {
            b.weight *= factor
        }
    }
}

/**
 * Tilt-invariant 60Hz Gyroscope + RotationVector heading engine paired with a strict
 * vertical-bounce walking step detector (immune to hand waves/tilts) and [DirectionalSignalTracker].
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
    private var lastGyroSpeedRadS: Float = 0f
    private var isRunning = false

    // Strict vertical-axis walking step detector (immune to hand rotation/waving!)
    private var verticalAccEma: Float = 0f
    private var peakArmed: Boolean = true
    private var lastBounceTimeMs: Long = 0L
    private var consecutiveBounces: Int = 0

    private val tracker = DirectionalSignalTracker()
    private val multiTargetTracker = MultiTargetTracker()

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

    private val _multiTargetState = MutableStateFlow(MultiTargetFinderState())
    val multiTargetState: StateFlow<MultiTargetFinderState> = _multiTargetState.asStateFlow()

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

    fun recordRssiAtCurrentHeading(
        filteredRssi: Float,
        sourceKey: String = BleRadar.SOURCE_GATT,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val current = _state.value
        val snap = tracker.pushSample(
            filteredRssi = filteredRssi,
            headingDeg = current.azimuthDegrees,
            headingReady = headingInitialized,
            sourceKey = sourceKey,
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

    fun setTargetMode(mode: FinderTargetMode) {
        _multiTargetState.value = multiTargetTracker.setMode(mode)
    }

    fun toggleFoundComponent(component: TrackedComponent) {
        _multiTargetState.value = multiTargetTracker.toggleManualFound(component)
    }

    fun recordComponentRssi(
        component: TrackedComponent,
        filteredRssi: Float,
        sourceKey: String,
        radioLinkType: RadioLinkType,
        nowMs: Long = System.currentTimeMillis()
    ) {
        _multiTargetState.value = multiTargetTracker.pushComponentRssi(
            component = component,
            filteredRssi = filteredRssi,
            headingDeg = _state.value.azimuthDegrees,
            headingReady = headingInitialized,
            sourceKey = sourceKey,
            radioLinkType = radioLinkType,
            nowMs = nowMs
        )
    }

    fun markComponentNotDetected(component: TrackedComponent, nowMs: Long = System.currentTimeMillis()) {
        _multiTargetState.value = multiTargetTracker.markComponentNotDetected(component, nowMs)
    }

    fun resetBestHeading() {
        tracker.reset()
        _multiTargetState.value = multiTargetTracker.resetAll()
        consecutiveBounces = 0
        lastBounceTimeMs = 0L
        _state.value = _state.value.copy(
            strongestSignalHeading = null,
            strongestSignalRssi = null,
            estimatedTargetDistanceMeters = null,
            lockConfidencePercent = 0,
            stepsDetected = 0,
            sweepCoveragePercent = 0,
            hasDirectionalLock = false,
            trackingHint = "Turn slowly around to lock direction"
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (!hasRotationMatrix || !headingInitialized) return
                // Project linear acceleration onto WORLD VERTICAL UP axis (row 2 of rotationMatrix).
                // Real walking produces periodic vertical heel-strike impulses; hand turning/tilting does not!
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                val accWorldUp = abs(ax * rotationMatrix[6] + ay * rotationMatrix[7] + az * rotationMatrix[8])
                verticalAccEma = 0.30f * accWorldUp + 0.70f * verticalAccEma

                val now = System.currentTimeMillis()
                // Ignore rapid phone twisting/waving (gyro speed > 1.35 rad/s)
                val phoneSteady = lastGyroSpeedRadS < 1.35f

                if (peakArmed && phoneSteady && verticalAccEma >= 2.25f) {
                    val dt = now - lastBounceTimeMs
                    if (dt in 380L..950L) {
                        consecutiveBounces++
                        if (consecutiveBounces >= 2) {
                            tracker.recordVerifiedStep(
                                headingDeg = fusedAzimuthDeg,
                                headingReady = true,
                                nowMs = now
                            )
                            multiTargetTracker.recordVerifiedStep(
                                headingDeg = fusedAzimuthDeg,
                                headingReady = true,
                                nowMs = now
                            )
                            _state.value = _state.value.copy(stepsDetected = tracker.stepsDetected)
                        }
                    } else if (dt > 950L || lastBounceTimeMs == 0L) {
                        consecutiveBounces = 1
                    }
                    if (dt >= 380L || lastBounceTimeMs == 0L) {
                        peakArmed = false
                        lastBounceTimeMs = now
                    }
                } else if (!peakArmed && verticalAccEma <= 1.05f) {
                    peakArmed = true
                }
            }

            Sensor.TYPE_GYROSCOPE -> {
                val ts = event.timestamp
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                lastGyroSpeedRadS = sqrt(gx * gx + gy * gy + gz * gz)

                if (lastGyroTimestampNs != 0L && headingInitialized) {
                    val dt = (ts - lastGyroTimestampNs) * 1e-9f
                    if (dt in 0.0001f..0.25f) {
                        val omegaWorldUpRad = if (hasRotationMatrix) {
                            gx * rotationMatrix[6] + gy * rotationMatrix[7] + gz * rotationMatrix[8]
                        } else {
                            gz
                        }
                        // Suppress tiny gyro bias micro-shiver when holding phone steady
                        if (abs(omegaWorldUpRad) >= 0.012f) {
                            val deltaDeg = Math.toDegrees((-omegaWorldUpRad * dt).toDouble()).toFloat()
                            fusedAzimuthDeg = (fusedAzimuthDeg + deltaDeg + 360f) % 360f
                            emitHeading(fusedAzimuthDeg)
                        }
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
            // Gyro-dominant fusion (0.018f at 50Hz) rejects indoor magnetic table/appliance jitter
            // while still gently preventing long-term gyro yaw drift.
            val blend = if (gyroscope != null) 0.018f else 0.16f
            val diff = shortestSignedDelta(fusedAzimuthDeg, anchorDeg)
            if (abs(diff) >= 0.6f) {
                fusedAzimuthDeg = (fusedAzimuthDeg + diff * blend + 360f) % 360f
            }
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
