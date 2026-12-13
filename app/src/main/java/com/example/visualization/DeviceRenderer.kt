package com.example.visualization

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.DeepOcean
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.IceBlue
import com.example.ui.theme.LightBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SecondaryBlue
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningOrange
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class RenderEngineMode(val label: String) {
    STUDIO_3D("Studio 3D"),
    FILAMENT_GLB("Filament GLB")
}

/**
 * Primary interactive 3D Device Renderer for BAZZ.
 * Supports smooth natural orbit, pitch, zoom, camera reset, and renders all 8 independent product
 * components (case body, hinge lid, charging slots, USB-C port, status LED, left/right earbuds,
 * and gold charging contacts) in either high-reliability Studio 3D or live Google Filament GLB mode.
 */
@Composable
fun DeviceRenderer(
    model: EarbudModelAsset,
    visualState: DeviceVisualState,
    telemetrySource: TelemetrySource,
    controller: CaseController = rememberCaseController(),
    renderMode: RenderEngineMode = RenderEngineMode.STUDIO_3D,
    enableAnimations: Boolean = true,
    showControls: Boolean = true,
    onToggleRenderMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val targets = remember(visualState) { AnimationEngine.resolveTargets(visualState) }

    val animSpec = if (enableAnimations) {
        spring<Float>(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow)
    } else {
        tween(durationMillis = 1)
    }

    val lidAngle by animateFloatAsState(
        targetValue = targets.lidAngleDeg,
        animationSpec = animSpec,
        label = "lidAngle"
    )
    val leftLift by animateFloatAsState(
        targetValue = targets.leftBudLift,
        animationSpec = animSpec,
        label = "leftLift"
    )
    val rightLift by animateFloatAsState(
        targetValue = targets.rightBudLift,
        animationSpec = animSpec,
        label = "rightLift"
    )
    val activeAlpha by animateFloatAsState(
        targetValue = if (targets.disconnected) 0.56f else 1.0f,
        animationSpec = tween(400),
        label = "activeAlpha"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "studioPulse")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulsePhase"
    )
    val floatOffset by infiniteTransition.animateFloat(
        initialValue = -3.5f,
        targetValue = 3.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floatOffset"
    )

    var filamentFailed by remember(model, renderMode) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .pointerInput(controller) {
                detectTransformGestures { _, pan, zoomChange, _ ->
                    controller.rotateBy(pan.x, pan.y)
                    if (zoomChange != 1f) {
                        controller.zoomBy(zoomChange)
                    }
                }
            }
            .testTag("device_3d_viewport")
    ) {
        if (renderMode == RenderEngineMode.FILAMENT_GLB && !filamentFailed) {
            FilamentGlbViewport(
                model = model,
                lidAngleDeg = lidAngle,
                leftLift = leftLift,
                rightLift = rightLift,
                controller = controller,
                onFallbackRequired = { filamentFailed = true },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Studio3DEarbudCanvas(
                model = model,
                targets = targets,
                lidAngleDeg = lidAngle,
                leftLift = leftLift,
                rightLift = rightLift,
                yawDeg = controller.yawDeg,
                pitchDeg = controller.pitchDeg,
                zoom = controller.zoom,
                activeAlpha = activeAlpha,
                pulsePhase = if (enableAnimations) pulsePhase else 0.5f,
                floatBob = if (enableAnimations && !targets.disconnected) floatOffset else 0f,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Top-left live telemetry vs interactive preview badge
        Surface(
            color = DeepOcean.copy(alpha = 0.72f),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(
                            color = when (telemetrySource) {
                                TelemetrySource.HARDWARE_VERIFIED -> SuccessGreen
                                TelemetrySource.ESTIMATED_STATE -> WarningOrange
                                TelemetrySource.INTERACTIVE_PREVIEW -> LightBlue
                            },
                            shape = CircleShape
                        )
                )
                Text(
                    text = telemetrySource.badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = PureWhite
                )
            }
        }

        // Top-right 3D camera & engine controls
        if (showControls) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                if (onToggleRenderMode != null) {
                    Surface(
                        onClick = onToggleRenderMode,
                        color = DeepOcean.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("toggle_3d_engine_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ViewInAr,
                                contentDescription = "Switch 3D Engine",
                                tint = IceBlue,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (renderMode == RenderEngineMode.FILAMENT_GLB && !filamentFailed) "GLB" else "3D",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureWhite
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { controller.focusEarbuds() },
                    modifier = Modifier
                        .size(34.dp)
                        .background(DeepOcean.copy(alpha = 0.72f), CircleShape)
                        .testTag("focus_earbuds_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CenterFocusStrong,
                        contentDescription = "Inspect Earbuds",
                        tint = PureWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = { controller.resetCamera() },
                    modifier = Modifier
                        .size(34.dp)
                        .background(DeepOcean.copy(alpha = 0.72f), CircleShape)
                        .testTag("reset_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset Camera",
                        tint = PureWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Subtle state caption bottom-center
        Surface(
            color = DeepOcean.copy(alpha = 0.60f),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        ) {
            Text(
                text = "${visualState.label} · Drag to orbit · Pinch to zoom",
                style = MaterialTheme.typography.labelSmall,
                color = MutedBlue,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun Studio3DEarbudCanvas(
    model: EarbudModelAsset,
    targets: AnimationTargets,
    lidAngleDeg: Float,
    leftLift: Float,
    rightLift: Float,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
    activeAlpha: Float,
    pulsePhase: Float,
    floatBob: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.56f + floatBob
        val baseScale = (minOf(size.width, size.height) / 360f) * zoom

        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        val sinYaw = sin(yawRad)
        val cosYaw = cos(yawRad)
        val sinPitch = sin(pitchRad)
        val cosPitch = cos(pitchRad)

        val isOppo = model == EarbudModelAsset.OPPO_ENCO_AIR5
        val caseW = (if (isOppo) 186f else 200f) * baseScale
        val caseH = (if (isOppo) 144f else 138f) * baseScale
        val corner = (if (isOppo) 58f else 48f) * baseScale
        val parallaxX = sinYaw * 24f * baseScale
        val perspectiveSquashY = (0.86f + 0.14f * cosPitch).coerceIn(0.68f, 1.05f)

        // Subtle Ocean Blue radial studio stage illumination
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    LightBlue.copy(alpha = 0.24f * activeAlpha),
                    SecondaryBlue.copy(alpha = 0.10f * activeAlpha),
                    Color.Transparent
                ),
                center = Offset(cx, cy - 10f * baseScale),
                radius = caseW * 1.18f
            ),
            radius = caseW * 1.18f,
            center = Offset(cx, cy - 10f * baseScale)
        )

        // Pedestal soft ground shadow
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF011326).copy(alpha = 0.62f * activeAlpha),
                    Color.Transparent
                ),
                center = Offset(cx - parallaxX * 0.3f, cy + caseH * 0.62f),
                radius = caseW * 0.66f
            ),
            topLeft = Offset(cx - caseW * 0.56f - parallaxX * 0.3f, cy + caseH * 0.50f),
            size = Size(caseW * 1.12f, caseH * 0.24f)
        )

        // Fully charged / case charging ambient energy halo
        if (targets.caseCharging || targets.fullyCharged) {
            val haloColor = if (targets.fullyCharged) SuccessGreen else LightBlue
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        haloColor.copy(alpha = (0.14f + 0.14f * pulsePhase) * activeAlpha),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy + caseH * 0.12f),
                    radius = caseW * (0.78f + 0.08f * pulsePhase)
                ),
                radius = caseW * (0.78f + 0.08f * pulsePhase),
                center = Offset(cx, cy + caseH * 0.12f)
            )
        }

        val lidOpenFraction = (lidAngleDeg / 100f).coerceIn(0f, 1f)
        val splitY = cy - caseH * 0.10f * perspectiveSquashY

        // 1. Rear open lid interior shell (drawn behind earbuds when lid is open)
        if (lidOpenFraction > 0.08f) {
            val lidHeightOpen = caseH * 0.54f * lidOpenFraction * perspectiveSquashY
            val lidTopY = splitY - lidHeightOpen - (sinPitch * 14f * baseScale)
            val lidLeft = cx - caseW * 0.49f - parallaxX * 0.35f
            val lidWidth = caseW * 0.98f

            // Lid outer back shell
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = if (isOppo) {
                        listOf(
                            Color(0xFFCDE2F4).copy(alpha = 0.78f * activeAlpha),
                            Color(0xFF8FB9DF).copy(alpha = 0.68f * activeAlpha)
                        )
                    } else {
                        listOf(
                            Color(0xFFEDF4FA).copy(alpha = 0.95f * activeAlpha),
                            Color(0xFFC7DAEA).copy(alpha = 0.92f * activeAlpha)
                        )
                    },
                    start = Offset(lidLeft, lidTopY),
                    end = Offset(lidLeft + lidWidth, splitY)
                ),
                topLeft = Offset(lidLeft, lidTopY),
                size = Size(lidWidth, lidHeightOpen + 18f * baseScale),
                cornerRadius = CornerRadius(corner * 0.92f, corner * 0.85f)
            )

            // Lid recessed inner cavity
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0A3052).copy(alpha = 0.80f * activeAlpha),
                        Color(0xFF154E7C).copy(alpha = 0.85f * activeAlpha)
                    ),
                    startY = lidTopY + 8f * baseScale,
                    endY = splitY
                ),
                topLeft = Offset(lidLeft + 10f * baseScale, lidTopY + 8f * baseScale),
                size = Size(lidWidth - 20f * baseScale, (lidHeightOpen - 4f * baseScale).coerceAtLeast(4f)),
                cornerRadius = CornerRadius(corner * 0.78f, corner * 0.72f)
            )

            // Specular highlight rim on open lid
            drawRoundRect(
                color = PureWhite.copy(alpha = (if (isOppo) 0.55f else 0.35f) * activeAlpha),
                topLeft = Offset(lidLeft + 2f, lidTopY + 2f),
                size = Size(lidWidth - 4f, lidHeightOpen + 14f * baseScale),
                cornerRadius = CornerRadius(corner * 0.90f, corner * 0.84f),
                style = Stroke(width = 1.5f * baseScale)
            )
        }

        // 2. Interior cradle deck & dual magnetic charging slots (visible as lid opens)
        val deckHeight = (22f + 20f * lidOpenFraction) * baseScale * perspectiveSquashY
        val deckLeft = cx - caseW * 0.46f
        val deckWidth = caseW * 0.92f
        if (lidOpenFraction > 0.04f || isOppo) {
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0D3558).copy(alpha = 0.92f * activeAlpha),
                        Color(0xFF1A527E).copy(alpha = 0.95f * activeAlpha)
                    )
                ),
                topLeft = Offset(deckLeft, splitY - deckHeight * 0.45f),
                size = Size(deckWidth, deckHeight)
            )

            // Left and Right charging slot cavities + gold pogo pins
            val slotSpacing = caseW * 0.21f
            listOf(-1f, 1f).forEach { side ->
                val sx = cx + side * slotSpacing + parallaxX * 0.15f
                val sy = splitY + 2f * baseScale
                drawOval(
                    color = Color(0xFF041A30).copy(alpha = 0.92f * activeAlpha),
                    topLeft = Offset(sx - 18f * baseScale, sy - 9f * baseScale),
                    size = Size(36f * baseScale, 18f * baseScale)
                )
                // Gold charging contact pins inside slot
                drawCircle(
                    color = Color(0xFFE8BC52).copy(alpha = 0.92f * activeAlpha),
                    radius = 2.6f * baseScale,
                    center = Offset(sx - 4.5f * baseScale, sy + 1f * baseScale)
                )
                drawCircle(
                    color = Color(0xFFE8BC52).copy(alpha = 0.92f * activeAlpha),
                    radius = 2.6f * baseScale,
                    center = Offset(sx + 4.5f * baseScale, sy + 1f * baseScale)
                )
            }
        }

        // 3. Independent Left & Right Earbuds (depth-sorted by yaw)
        val drawLeftFirst = sinYaw >= 0f
        val budOrder = if (drawLeftFirst) listOf(-1f, 1f) else listOf(1f, -1f)
        budOrder.forEach { side ->
            val lift = if (side < 0f) leftLift else rightLift
            val charging = if (side < 0f) targets.leftCharging else targets.rightCharging
            val showBud = lidOpenFraction > 0.10f || lift > 0.08f || isOppo
            if (showBud) {
                val budAlpha = if (lidOpenFraction <= 0.10f && lift <= 0.08f && isOppo) {
                    0.34f * activeAlpha // visible subtly through OPPO translucent lid!
                } else {
                    activeAlpha
                }
                drawSculptedEarbud(
                    centerX = cx + side * (caseW * 0.21f + lift * 28f * baseScale) + parallaxX * (0.2f + lift * 0.4f),
                    baseY = splitY + 12f * baseScale - lift * 76f * baseScale - (if (lift > 0.5f) floatBob * 0.6f else 0f),
                    sideSign = side,
                    scale = baseScale * (1f + lift * 0.08f),
                    isOppo = isOppo,
                    isCharging = charging,
                    tiltDeg = side * (8f + lift * 10f) + sinYaw * 10f,
                    alpha = budAlpha,
                    pulsePhase = pulsePhase
                )
            }
        }

        // 4. Lower Charging Case Body (front wall wrapping over seated earbud stems)
        val bodyTop = splitY
        val bodyHeight = caseH * 0.60f * perspectiveSquashY
        val bodyLeft = cx - caseW * 0.5f
        val bodyLightShift = (0.35f + sinYaw * 0.25f).coerceIn(0.1f, 0.9f)

        val bodyPath = Path().apply {
            val r = corner * 0.92f
            moveTo(bodyLeft, bodyTop)
            lineTo(bodyLeft + caseW, bodyTop)
            lineTo(bodyLeft + caseW, bodyTop + bodyHeight - r)
            cubicTo(
                bodyLeft + caseW, bodyTop + bodyHeight,
                bodyLeft + caseW - r * 0.3f, bodyTop + bodyHeight,
                bodyLeft + caseW - r, bodyTop + bodyHeight
            )
            lineTo(bodyLeft + r, bodyTop + bodyHeight)
            cubicTo(
                bodyLeft + r * 0.3f, bodyTop + bodyHeight,
                bodyLeft, bodyTop + bodyHeight,
                bodyLeft, bodyTop + bodyHeight - r
            )
            close()
        }

        drawPath(
            path = bodyPath,
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color(if (isOppo) 0xFFB8D4EA else 0xFFC5D7E6).copy(alpha = activeAlpha),
                    bodyLightShift to Color(if (isOppo) 0xFFF2F8FD else 0xFFF7FAFD).copy(alpha = activeAlpha),
                    0.78f to Color(if (isOppo) 0xFFD4E6F5 else 0xFFDCE8F2).copy(alpha = activeAlpha),
                    1.0f to Color(if (isOppo) 0xFF9EC0DC else 0xFFAEC5D8).copy(alpha = activeAlpha)
                ),
                startX = bodyLeft,
                endX = bodyLeft + caseW
            )
        )

        // Subtle parting-line groove shadow
        drawLine(
            color = Color(0xFF0A3254).copy(alpha = 0.28f * activeAlpha),
            start = Offset(bodyLeft + 4f * baseScale, bodyTop + 1f),
            end = Offset(bodyLeft + caseW - 4f * baseScale, bodyTop + 1f),
            strokeWidth = 2f * baseScale
        )

        // Subtle thumb lip indentation (signature hardware detail)
        drawRoundRect(
            color = Color(0xFF6B93B5).copy(alpha = 0.34f * activeAlpha),
            topLeft = Offset(cx - 22f * baseScale + parallaxX * 0.3f, bodyTop + 2f * baseScale),
            size = Size(44f * baseScale, 5.5f * baseScale),
            cornerRadius = CornerRadius(4f * baseScale, 4f * baseScale)
        )

        // 5. Front Status LED Indicator
        val ledColor = when {
            targets.disconnected -> MutedBlue.copy(alpha = 0.35f)
            targets.lowBattery -> ErrorRed
            targets.fullyCharged -> SuccessGreen
            targets.caseCharging || targets.leftCharging || targets.rightCharging -> WarningOrange
            else -> SuccessGreen
        }
        val ledCenter = Offset(cx + parallaxX * 0.38f, bodyTop + bodyHeight * 0.38f)
        if (!targets.disconnected) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ledColor.copy(alpha = (0.48f + 0.35f * pulsePhase) * activeAlpha),
                        Color.Transparent
                    ),
                    center = ledCenter,
                    radius = 15f * baseScale
                ),
                radius = 15f * baseScale,
                center = ledCenter
            )
        }
        drawCircle(
            color = ledColor.copy(alpha = activeAlpha),
            radius = 3.8f * baseScale,
            center = ledCenter
        )

        // 6. USB-C Port Bezel on bottom edge (prominent when tilted upward/inspecting port)
        val usbcVisibility = ((-pitchDeg + 18f) / 48f).coerceIn(0.28f, 1f)
        val usbcY = bodyTop + bodyHeight - 5.5f * baseScale
        drawRoundRect(
            color = Color(0xFF274560).copy(alpha = usbcVisibility * activeAlpha),
            topLeft = Offset(cx - 14f * baseScale + parallaxX * 0.25f, usbcY),
            size = Size(28f * baseScale, 6.5f * baseScale),
            cornerRadius = CornerRadius(4f * baseScale, 4f * baseScale)
        )
        drawRoundRect(
            color = Color(0xFF8EA9C0).copy(alpha = usbcVisibility * activeAlpha),
            topLeft = Offset(cx - 14f * baseScale + parallaxX * 0.25f, usbcY),
            size = Size(28f * baseScale, 6.5f * baseScale),
            cornerRadius = CornerRadius(4f * baseScale, 4f * baseScale),
            style = Stroke(width = 1.2f * baseScale)
        )

        // USB-C Charging Cable Glow Indicator when Case Charging is active
        if (targets.caseCharging) {
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        SuccessGreen.copy(alpha = 0.85f),
                        LightBlue.copy(alpha = 0.55f),
                        Color.Transparent
                    ),
                    startY = usbcY + 6f * baseScale,
                    endY = usbcY + 46f * baseScale
                ),
                start = Offset(cx + parallaxX * 0.25f, usbcY + 6f * baseScale),
                end = Offset(cx + parallaxX * 0.25f, usbcY + 46f * baseScale),
                strokeWidth = 6f * baseScale,
                cap = StrokeCap.Round
            )
        }

        // 7. Closed / Partially Closed Front Case Lid (folds smoothly over top)
        if (lidOpenFraction < 0.32f) {
            val closeFactor = 1f - (lidOpenFraction / 0.32f)
            val closedLidH = caseH * 0.44f * closeFactor * perspectiveSquashY
            val lidTop = bodyTop - closedLidH
            val lidPath = Path().apply {
                val r = corner * 0.90f
                moveTo(bodyLeft, bodyTop)
                lineTo(bodyLeft, lidTop + r)
                cubicTo(
                    bodyLeft, lidTop,
                    bodyLeft + r * 0.3f, lidTop,
                    bodyLeft + r, lidTop
                )
                lineTo(bodyLeft + caseW - r, lidTop)
                cubicTo(
                    bodyLeft + caseW - r * 0.3f, lidTop,
                    bodyLeft + caseW, lidTop,
                    bodyLeft + caseW, lidTop + r
                )
                lineTo(bodyLeft + caseW, bodyTop)
                close()
            }
            val lidAlpha = (if (isOppo) 0.72f else 0.98f) * activeAlpha
            drawPath(
                path = lidPath,
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(if (isOppo) 0xFFA5CBE8 else 0xFFCEDEEB).copy(alpha = lidAlpha),
                        bodyLightShift to Color(if (isOppo) 0xFFEAF5FD else 0xFFFFFFFF).copy(alpha = lidAlpha),
                        1.0f to Color(if (isOppo) 0xFF9AC2E2 else 0xFFB8CCE0).copy(alpha = lidAlpha)
                    ),
                    startX = bodyLeft,
                    endX = bodyLeft + caseW
                )
            )
            // Top glossy specular sweep on lid
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        PureWhite.copy(alpha = (if (isOppo) 0.58f else 0.38f) * closeFactor * activeAlpha),
                        Color.Transparent
                    ),
                    startX = bodyLeft + caseW * 0.14f,
                    endX = bodyLeft + caseW * 0.72f
                ),
                topLeft = Offset(bodyLeft + caseW * 0.18f, lidTop + 7f * baseScale),
                size = Size(caseW * 0.56f, 9f * baseScale),
                cornerRadius = CornerRadius(5f * baseScale, 5f * baseScale)
            )
        }

        // Case rim edge finish
        drawPath(
            path = bodyPath,
            color = PureWhite.copy(alpha = 0.28f * activeAlpha),
            style = Stroke(width = 1.2f * baseScale)
        )
    }
}

private fun DrawScope.drawSculptedEarbud(
    centerX: Float,
    baseY: Float,
    sideSign: Float,
    scale: Float,
    isOppo: Boolean,
    isCharging: Boolean,
    tiltDeg: Float,
    alpha: Float,
    pulsePhase: Float
) {
    withTransform({
        rotate(degrees = tiltDeg, pivot = Offset(centerX, baseY))
    }) {
        // Charging glow aura behind seated earbud
        if (isCharging) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        SuccessGreen.copy(alpha = (0.28f + 0.22f * pulsePhase) * alpha),
                        Color.Transparent
                    ),
                    center = Offset(centerX, baseY - 12f * scale),
                    radius = 30f * scale
                ),
                radius = 30f * scale,
                center = Offset(centerX, baseY - 12f * scale)
            )
        }

        val stemW = (if (isOppo) 12.5f else 14f) * scale
        val stemH = (if (isOppo) 44f else 48f) * scale
        val stemLeft = centerX - stemW * 0.5f
        val stemTop = baseY - stemH * 0.65f

        // Earbud stem
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFFC8D9E8).copy(alpha = alpha),
                    Color(0xFFFFFFFF).copy(alpha = alpha),
                    Color(0xFFD5E4F0).copy(alpha = alpha)
                ),
                startX = stemLeft,
                endX = stemLeft + stemW
            ),
            topLeft = Offset(stemLeft, stemTop),
            size = Size(stemW, stemH),
            cornerRadius = CornerRadius(stemW * 0.5f, stemW * 0.5f)
        )

        // Metallic touch sensor band on upper stem
        drawRoundRect(
            color = Color(0xFF9FBBD4).copy(alpha = 0.65f * alpha),
            topLeft = Offset(stemLeft + 2.5f * scale, stemTop + 7f * scale),
            size = Size(stemW - 5f * scale, 12f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )

        // Gold charging contact ring at bottom tip of stem
        drawRoundRect(
            color = Color(0xFFE7BC54).copy(alpha = 0.95f * alpha),
            topLeft = Offset(stemLeft + 2f * scale, stemTop + stemH - 4.5f * scale),
            size = Size(stemW - 4f * scale, 4f * scale),
            cornerRadius = CornerRadius(2f * scale, 2f * scale)
        )

        // Sculpted acoustic head bulb
        val headCx = centerX - sideSign * 6f * scale
        val headCy = stemTop + 4f * scale
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFFFFF).copy(alpha = alpha),
                    Color(0xFFE1EDF7).copy(alpha = alpha),
                    Color(0xFFB3CCE0).copy(alpha = alpha)
                ),
                center = Offset(headCx - 4f * scale, headCy - 5f * scale),
                radius = 22f * scale
            ),
            topLeft = Offset(headCx - 16f * scale, headCy - 17f * scale),
            size = Size(32f * scale, 31f * scale)
        )

        // Acoustic ANC / pressure equalization vent grille
        drawRoundRect(
            color = Color(0xFF143554).copy(alpha = 0.85f * alpha),
            topLeft = Offset(headCx - 3f * scale, headCy - 5f * scale),
            size = Size(6.5f * scale, 10f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )

        // Ergonomic silicone eartip angled inward
        val tipCx = headCx - sideSign * 16f * scale
        val tipCy = headCy + 2f * scale
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFEAF3FA).copy(alpha = 0.95f * alpha),
                    Color(0xFFAEC7DC).copy(alpha = 0.92f * alpha)
                ),
                center = Offset(tipCx, tipCy - 3f * scale),
                radius = 14f * scale
            ),
            topLeft = Offset(tipCx - 10f * scale, tipCy - 11f * scale),
            size = Size(20f * scale, 22f * scale)
        )
    }
}
