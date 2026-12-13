package com.example.features.headtracking

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.locator.HeadTrackingState
import com.example.ui.components.IosGroupedCard
import com.example.ui.components.IosToggleRow
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.AppleRed
import com.example.ui.theme.DarkCardSurface
import com.example.ui.theme.DarkElevatedSurface
import com.example.ui.theme.DarkHairline
import com.example.ui.theme.MutedGray
import com.example.ui.theme.OledBlack
import com.example.ui.theme.PureWhite

@Composable
fun HeadTrackingScreen(
    headGesturesEnabled: Boolean,
    trackingState: HeadTrackingState,
    onToggleHeadGestures: (Boolean) -> Unit,
    onStartTracking: () -> Unit,
    onStopTracking: () -> Unit,
    onTestGestures: () -> Unit,
    onManualDragTest: (Float, Float) -> Unit,
    onBack: () -> Unit
) {
    var showInfoDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { onStartTracking() }
    DisposableEffect(Unit) { onDispose { onStopTracking() } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("head_tracking_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top header bar matching reference Panel 4
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp)
                    .background(DarkCardSurface, CircleShape)
                    .testTag("head_tracking_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "Back",
                    tint = PureWhite
                )
            }
            Text(
                text = "Head Tracking",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = PureWhite
            )
            IconButton(
                onClick = { showInfoDialog = true },
                modifier = Modifier
                    .size(40.dp)
                    .background(DarkCardSurface, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = "Head Tracking Info",
                    tint = PureWhite,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Head Gestures Toggle
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IosGroupedCard {
                IosToggleRow(
                    title = "Head Gestures",
                    checked = headGesturesEnabled,
                    tag = "head_gestures_toggle",
                    onCheckedChange = onToggleHeadGestures
                )
            }
            Text(
                text = "Nod to answer calls, and shake your head to decline.",
                style = MaterialTheme.typography.bodySmall,
                color = MutedGray,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }

        // Head Orientation Live Card
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Head Orientation",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = PureWhite,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = DarkCardSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { _, drag ->
                            onManualDragTest(drag.x * 0.25f, drag.y * 0.25f)
                        }
                    }
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    HeadOrientationAvatarCanvas(
                        pitchDeg = trackingState.pitchDeg,
                        yawDeg = trackingState.yawDeg,
                        modifier = Modifier.fillMaxSize()
                    )
                    Text(
                        text = "Pitch: ${trackingState.pitchDeg.toInt()}°  Yaw: ${trackingState.yawDeg.toInt()}°",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedGray,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp)
                    )
                }
            }
        }

        // Velocity Live Dual-Trace Waveform Chart
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Velocity",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = PureWhite,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = DarkCardSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                    VelocityWaveformCanvas(
                        horizontal = trackingState.horizontalHistory,
                        vertical = trackingState.verticalHistory,
                        modifier = Modifier.fillMaxSize()
                    )
                    // Legend top-right
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(modifier = Modifier.size(7.dp).background(AppleBlue, CircleShape))
                            Text("Horizontal", style = MaterialTheme.typography.labelSmall, color = MutedGray)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(modifier = Modifier.size(7.dp).background(AppleRed, CircleShape))
                            Text("Vertical", style = MaterialTheme.typography.labelSmall, color = MutedGray)
                        }
                    }
                    Text(
                        text = "200.0",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedGray,
                        modifier = Modifier.align(Alignment.TopStart)
                    )
                    Text(
                        text = "-200.0",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedGray,
                        modifier = Modifier.align(Alignment.BottomStart)
                    )
                }
            }
        }

        // Test Head Gestures Pill Button
        Surface(
            onClick = onTestGestures,
            shape = RoundedCornerShape(50),
            color = if (trackingState.isTestingGesture) AppleBlue else DarkCardSurface,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("test_head_gestures_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = if (trackingState.isTestingGesture) "Listening for Gesture…" else "Test Head Gestures",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                    color = PureWhite
                )
            }
        }

        Text(
            text = trackingState.lastDetectedGesture,
            style = MaterialTheme.typography.bodyMedium,
            color = MutedGray,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("head_gesture_result_text")
        )

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("About Head Tracking") },
            text = {
                Text(
                    "Uses your phone's real gyroscope and rotation vector sensors to visualize orientation and angular velocity in real time. On devices without a physical gyroscope, you can drag the head orientation card to test gesture detection."
                )
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) { Text("Done") }
            }
        )
    }
}

@Composable
private fun HeadOrientationAvatarCanvas(
    pitchDeg: Float,
    yawDeg: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val headR = minOf(size.width, size.height) * 0.30f
        val strokeW = 3.2.dp.toPx()

        val shiftX = (yawDeg / 45f).coerceIn(-1f, 1f) * headR * 0.36f
        val shiftY = (pitchDeg / 45f).coerceIn(-1f, 1f) * headR * 0.32f

        // Left & right earcups / earbuds on head sides
        val earW = headR * 0.24f
        val earH = headR * 0.54f
        drawRoundRect(
            color = PureWhite,
            topLeft = Offset(cx - headR - earW * 0.85f - shiftX * 0.2f, cy - earH * 0.5f),
            size = Size(earW, earH),
            cornerRadius = CornerRadius(earW * 0.5f, earW * 0.5f),
            style = Stroke(width = strokeW)
        )
        drawRoundRect(
            color = PureWhite,
            topLeft = Offset(cx + headR - earW * 0.15f - shiftX * 0.2f, cy - earH * 0.5f),
            size = Size(earW, earH),
            cornerRadius = CornerRadius(earW * 0.5f, earW * 0.5f),
            style = Stroke(width = strokeW)
        )

        // Head outline circle
        drawCircle(
            color = PureWhite,
            radius = headR,
            center = Offset(cx, cy),
            style = Stroke(width = strokeW)
        )

        // Eyes (track pitch & yaw cleanly)
        val eyeY = cy - headR * 0.18f + shiftY
        val eyeSpan = headR * 0.34f
        drawLine(
            color = PureWhite,
            start = Offset(cx - eyeSpan + shiftX, eyeY - headR * 0.12f),
            end = Offset(cx - eyeSpan + shiftX, eyeY + headR * 0.08f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = PureWhite,
            start = Offset(cx + eyeSpan + shiftX, eyeY - headR * 0.12f),
            end = Offset(cx + eyeSpan + shiftX, eyeY + headR * 0.08f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Friendly minimal smile arc
        val smileR = headR * 0.48f
        drawArc(
            color = PureWhite,
            startAngle = 22f,
            sweepAngle = 136f,
            useCenter = false,
            topLeft = Offset(cx - smileR + shiftX, cy - smileR * 0.35f + shiftY),
            size = Size(smileR * 2f, smileR * 1.45f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun VelocityWaveformCanvas(
    horizontal: List<Float>,
    vertical: List<Float>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f

        // Crisp background coordinate grid
        val cols = 12
        val rows = 6
        for (c in 0..cols) {
            val x = (w / cols) * c
            drawLine(
                color = DarkHairline.copy(alpha = 0.7f),
                start = Offset(x, 0f),
                end = Offset(x, h),
                strokeWidth = 0.8.dp.toPx()
            )
        }
        for (r in 0..rows) {
            val y = (h / rows) * r
            drawLine(
                color = if (r == rows / 2) DarkElevatedSurface else DarkHairline.copy(alpha = 0.7f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (r == rows / 2) 1.3.dp.toPx() else 0.8.dp.toPx()
            )
        }

        fun drawSeries(series: List<Float>, color: Color) {
            if (series.size < 2) return
            val step = w / (series.size - 1)
            val path = Path()
            series.forEachIndexed { idx, value ->
                val norm = (value / 200f).coerceIn(-1f, 1f)
                val x = idx * step
                val y = midY - norm * (h * 0.44f)
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        drawSeries(horizontal, AppleBlue)
        drawSeries(vertical, AppleRed)
    }
}
