package com.example.locator

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

data class CompassHeadingState(
    val azimuthDegrees: Float = 0f,
    val cardinalDirection: String = "N",
    val sensorsAvailable: Boolean = true,
    val strongestSignalHeading: Float? = null,
    val strongestSignalRssi: Float? = null
)

/**
 * Uses Android Accelerometer + Magnetometer to track compass heading and remember
 * which orientation observed the strongest BLE signal during a sweep.
 * Explicitly does NOT claim UWB or directional AoA tracking.
 */
class CompassEngine(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeo = false
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private val _state = MutableStateFlow(
        CompassHeadingState(sensorsAvailable = accelerometer != null && magnetometer != null)
    )
    val state: StateFlow<CompassHeadingState> = _state.asStateFlow()

    fun start() {
        val sm = sensorManager ?: return
        if (accelerometer != null && magnetometer != null) {
            sm.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
            sm.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    fun recordRssiAtCurrentHeading(filteredRssi: Float) {
        val current = _state.value
        val prevBest = current.strongestSignalRssi
        if (prevBest == null || filteredRssi > prevBest) {
            _state.value = current.copy(
                strongestSignalHeading = current.azimuthDegrees,
                strongestSignalRssi = filteredRssi
            )
        }
    }

    fun resetBestHeading() {
        _state.value = _state.value.copy(strongestSignalHeading = null, strongestSignalRssi = null)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, gravity, 0, 3)
                hasGravity = true
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, geomagnetic, 0, 3)
                hasGeo = true
            }
        }
        if (hasGravity && hasGeo && SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            val rawDeg = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
            val normalized = (rawDeg + 360f) % 360f
            _state.value = _state.value.copy(
                azimuthDegrees = normalized,
                cardinalDirection = toCardinal(normalized)
            )
        }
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
