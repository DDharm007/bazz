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
import kotlin.math.roundToInt

data class HeadTrackingState(
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f,
    val horizontalVelocityDegPerSec: Float = 0f,
    val verticalVelocityDegPerSec: Float = 0f,
    val horizontalHistory: List<Float> = List(72) { 0f },
    val verticalHistory: List<Float> = List(72) { 0f },
    val gyroscopeAvailable: Boolean = true,
    val isTestingGesture: Boolean = false,
    val lastDetectedGesture: String = "Tap \"Test Head Gestures\" to sample nod or shake"
)

/**
 * Live Head Orientation & Angular Velocity tracker powered by Android Gyroscope & Rotation Vector
 * sensors. Supports real nod ("Yes") and shake ("No") gesture recognition during test sampling.
 */
class HeadTrackingEngine(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val rotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val horizDeque = ArrayDeque<Float>(80).apply { repeat(72) { addLast(0f) } }
    private val vertDeque = ArrayDeque<Float>(80).apply { repeat(72) { addLast(0f) } }

    private val rotMatrix = FloatArray(9)
    private val orient = FloatArray(3)
    private var baselinePitch: Float? = null
    private var baselineYaw: Float? = null

    private var peakHorizDuringTest = 0f
    private var peakVertDuringTest = 0f
    private var testStartMs = 0L

    private val _state = MutableStateFlow(
        HeadTrackingState(gyroscopeAvailable = gyroscope != null || rotationVector != null)
    )
    val state: StateFlow<HeadTrackingState> = _state.asStateFlow()

    fun start() {
        val sm = sensorManager ?: return
        baselinePitch = null
        baselineYaw = null
        gyroscope?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        rotationVector?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    fun recenter() {
        baselinePitch = null
        baselineYaw = null
        _state.value = _state.value.copy(pitchDeg = 0f, yawDeg = 0f)
    }

    fun startGestureTest() {
        peakHorizDuringTest = 0f
        peakVertDuringTest = 0f
        testStartMs = System.currentTimeMillis()
        _state.value = _state.value.copy(
            isTestingGesture = true,
            lastDetectedGesture = "Listening… Nod (Yes) or shake (No) gently"
        )
    }

    /**
     * Allows manual tilt/drag testing on devices or emulators without physical gyroscope hardware.
     */
    fun applyManualTestImpulse(deltaYawDeg: Float, deltaPitchDeg: Float) {
        val nextYaw = (_state.value.yawDeg + deltaYawDeg).coerceIn(-45f, 45f)
        val nextPitch = (_state.value.pitchDeg + deltaPitchDeg).coerceIn(-35f, 35f)
        val hVel = (deltaYawDeg * 14f).coerceIn(-200f, 200f)
        val vVel = (deltaPitchDeg * 14f).coerceIn(-200f, 200f)
        pushVelocitySample(hVel, vVel, nextPitch, nextYaw)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                // rad/s -> deg/s
                val vVel = Math.toDegrees(event.values[0].toDouble()).toFloat().coerceIn(-200f, 200f)
                val hVel = Math.toDegrees(event.values[1].toDouble()).toFloat().coerceIn(-200f, 200f)
                pushVelocitySample(hVel, vVel, _state.value.pitchDeg, _state.value.yawDeg)
            }
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orient)
                val rawYaw = Math.toDegrees(orient[0].toDouble()).toFloat()
                val rawPitch = Math.toDegrees(orient[1].toDouble()).toFloat()
                if (baselinePitch == null) baselinePitch = rawPitch
                if (baselineYaw == null) baselineYaw = rawYaw
                val relPitch = (rawPitch - (baselinePitch ?: 0f)).coerceIn(-45f, 45f)
                val relYaw = (((rawYaw - (baselineYaw ?: 0f)) + 540f) % 360f - 180f).coerceIn(-60f, 60f)
                _state.value = _state.value.copy(
                    pitchDeg = relPitch.roundToInt().toFloat(),
                    yawDeg = relYaw.roundToInt().toFloat()
                )
            }
        }
    }

    private fun pushVelocitySample(hVel: Float, vVel: Float, pitch: Float, yaw: Float) {
        horizDeque.addLast(hVel)
        if (horizDeque.size > 72) horizDeque.removeFirst()
        vertDeque.addLast(vVel)
        if (vertDeque.size > 72) vertDeque.removeFirst()

        var testing = _state.value.isTestingGesture
        var label = _state.value.lastDetectedGesture

        if (testing) {
            if (abs(hVel) > peakHorizDuringTest) peakHorizDuringTest = abs(hVel)
            if (abs(vVel) > peakVertDuringTest) peakVertDuringTest = abs(vVel)
            val elapsed = System.currentTimeMillis() - testStartMs
            if (peakHorizDuringTest > 55f && peakHorizDuringTest > peakVertDuringTest * 1.35f) {
                testing = false
                label = "\"No\" gesture detected"
            } else if (peakVertDuringTest > 55f && peakVertDuringTest > peakHorizDuringTest * 1.35f) {
                testing = false
                label = "\"Yes\" gesture detected"
            } else if (elapsed > 3_600L) {
                testing = false
                label = "No clear gesture detected — try again"
            }
        }

        _state.value = _state.value.copy(
            pitchDeg = pitch,
            yawDeg = yaw,
            horizontalVelocityDegPerSec = hVel,
            verticalVelocityDegPerSec = vVel,
            horizontalHistory = horizDeque.toList(),
            verticalHistory = vertDeque.toList(),
            isTestingGesture = testing,
            lastDetectedGesture = label
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
