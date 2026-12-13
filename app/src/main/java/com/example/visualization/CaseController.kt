package com.example.visualization

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Stable
class CaseController(
    initialYaw: Float = -18f,
    initialPitch: Float = 14f,
    initialZoom: Float = 1.0f
) {
    var yawDeg by mutableFloatStateOf(initialYaw)
    var pitchDeg by mutableFloatStateOf(initialPitch)
    var zoom by mutableFloatStateOf(initialZoom)

    fun rotateBy(deltaX: Float, deltaY: Float) {
        yawDeg = (yawDeg + deltaX * 0.45f) % 360f
        pitchDeg = (pitchDeg - deltaY * 0.35f).coerceIn(-38f, 48f)
    }

    fun zoomBy(scaleFactor: Float) {
        zoom = (zoom * scaleFactor).coerceIn(0.72f, 1.65f)
    }

    fun resetCamera() {
        yawDeg = -18f
        pitchDeg = 14f
        zoom = 1.0f
    }

    fun focusEarbuds() {
        yawDeg = 0f
        pitchDeg = 8f
        zoom = 1.28f
    }

    fun inspectUsbCPort() {
        yawDeg = 0f
        pitchDeg = -32f
        zoom = 1.22f
    }
}

@Composable
fun rememberCaseController(): CaseController = remember { CaseController() }
