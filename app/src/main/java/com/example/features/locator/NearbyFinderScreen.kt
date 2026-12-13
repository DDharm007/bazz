package com.example.features.locator

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.deviceengine.ActiveDeviceSession
import com.example.locator.BleRadarState
import com.example.locator.CompassHeadingState
import com.example.locator.ProximityEngine
import com.example.locator.ProximityZone
import com.example.ui.components.HonestyNoticeCard
import com.example.ui.theme.DeepOcean
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MidnightOcean
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SubtleBorderBlue
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningOrange

/**
 * Full-screen Deep Ocean Blue Nearby Finder guided by live BLE RSSI + Accelerometer/Magnetometer
 * compass orientation sweep. Explicitly never claims UWB or true directional AoA tracking.
 */
@Composable
fun NearbyFinderScreen(
    session: ActiveDeviceSession,
    radarState: BleRadarState,
    compassState: CompassHeadingState,
    onStartRadar: () -> Unit,
    onStopRadar: () -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(Unit) {
        onStartRadar()
    }
    DisposableEffect(Unit) {
        onDispose { onStopRadar() }
    }

    val active = radarState.activeReading
    val zone = active?.zone ?: ProximityZone.SIGNAL_LOST
    val strength = ProximityEngine.normalizedSignalMeter(active?.filteredRssi)
    val animatedStrength by animateFloatAsState(
        targetValue = strength,
        animationSpec = spring(dampingRatio = 0.75f),
        label = "signalStrength"
    )
    val relativeBestAngle = compassState.strongestSignalHeading?.let { best ->
        ((best - compassState.azimuthDegrees + 540f) % 360f) - 180f
    } ?: 0f

    val accent = when (zone) {
        ProximityZone.VERY_CLOSE -> SuccessGreen
        ProximityZone.NEARBY -> IceBlue
        ProximityZone.GETTING_FARTHER -> WarningOrange
        else -> MutedBlue
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DeepOcean, MidnightOcean)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("nearby_finder_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("nearby_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = PureWhite
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Nearby Finder", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Text(session.deviceName, style = MaterialTheme.typography.labelSmall, color = MutedBlue)
            }
            Spacer(modifier = Modifier.size(48.dp))
        }

        Spacer(modifier = Modifier.weight(0.5f))

        // Central animated directional sweep & compass gauge
        Box(
            modifier = Modifier.size(260.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension * 0.44f

                drawCircle(
                    color = SubtleBorderBlue.copy(alpha = 0.45f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )

                // Signal strength progress arc
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedStrength,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                )

                // Strongest-observed sweep pointer (only drawn when a real BLE peak was sampled)
                if (compassState.strongestSignalHeading != null && active != null) {
                    rotate(degrees = relativeBestAngle, pivot = center) {
                        val arrowPath = Path().apply {
                            moveTo(center.x, center.y - radius * 0.68f)
                            lineTo(center.x - 18.dp.toPx(), center.y - radius * 0.30f)
                            lineTo(center.x + 18.dp.toPx(), center.y - radius * 0.30f)
                            close()
                        }
                        drawPath(arrowPath, color = PureWhite)
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = zone.label,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = PureWhite,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = active?.let { "${it.filteredRssi.toInt()} dBm" } ?: "Searching…",
                    style = MaterialTheme.typography.titleLarge,
                    color = accent
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (compassState.sensorsAvailable) {
                        "Heading ${compassState.azimuthDegrees.toInt()}° ${compassState.cardinalDirection}"
                    } else {
                        "Compass sensors unavailable"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MutedBlue
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = if (active != null) zone.guidance else "Walk slowly and rotate 360° to sample live BLE advertisements.",
            style = MaterialTheme.typography.bodyLarge,
            color = PureWhite,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.weight(1f))

        HonestyNoticeCard(
            title = "Compass-Assisted BLE Sweep",
            body = "Pointer marks the phone orientation where the strongest BLE RSSI was last sampled. Standard Bluetooth does not provide UWB precision or true directional tracking."
        )

        Spacer(modifier = Modifier.height(14.dp))

        Button(
            onClick = { if (radarState.isScanning) onStopRadar() else onStartRadar() },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PureWhite,
                contentColor = OceanBlue
            )
        ) {
            Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text(if (radarState.isScanning) "Pause Scanning" else "Resume Scanning")
        }
    }
}
