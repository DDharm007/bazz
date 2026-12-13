package com.example.features.locator

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.LocateAudioTarget
import com.example.core.database.SavedDeviceEntity
import com.example.core.permissions.PermissionManager
import com.example.core.permissions.PermissionSnapshot
import com.example.deviceengine.ActiveDeviceSession
import com.example.locator.BleRadar
import com.example.locator.BleRadarState
import com.example.locator.CompassHeadingState
import com.example.locator.LastKnownLocationProvider
import com.example.locator.PhoneLocationPoint
import com.example.locator.ProximityEngine
import com.example.locator.ProximityZone
import com.example.ui.theme.PureWhite
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val PrecisionCharcoalTop = Color(0xFF141518)
private val PrecisionCharcoalBottom = Color(0xFF050507)
private val PrecisionLockedTop = Color(0xFF132C1C)
private val PrecisionLockedBottom = Color(0xFF08140D)
private val PrecisionGreenTop = Color(0xFF2ED14B)
private val PrecisionGreenBottom = Color(0xFF159C32)
private val PrecisionHereTop = Color(0xFF34D859)
private val PrecisionHereBottom = Color(0xFF1EB43E)

/**
 * Apple Find My-style real-time Precision Finding screen.
 * Uses 60Hz Gyroscope + Rotation Vector fusion locked onto the world heading where the strongest
 * live Bluetooth earphone signal (GATT `readRemoteRssi()` / BLE scan) was detected — or live GPS
 * bearing when out of Bluetooth range. Continuously rotates in real time as you move and turn.
 */
@Composable
fun NearbyFinderScreen(
    session: ActiveDeviceSession,
    savedDevices: List<SavedDeviceEntity>,
    radarState: BleRadarState,
    compassState: CompassHeadingState,
    livePhoneLocation: PhoneLocationPoint?,
    locationServiceEnabled: Boolean,
    activeLocateAudio: LocateAudioTarget,
    permissions: PermissionSnapshot,
    onRefreshPermissions: () -> Unit,
    onStartRadar: () -> Unit,
    onStopRadar: () -> Unit,
    onResetSweep: () -> Unit,
    onToggleLocateAudio: (LocateAudioTarget) -> Unit,
    onAlignmentHaptic: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var useFeet by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
        onStartRadar()
    }

    LaunchedEffect(Unit) {
        val missing = buildList {
            if (!permissions.allBluetoothGranted) addAll(PermissionManager.requiredBluetoothPermissions())
            if (!permissions.locationGranted) addAll(PermissionManager.requiredLocationPermissions())
        }.distinct()
        if (missing.isEmpty()) {
            onStartRadar()
        } else {
            permLauncher.launch(missing.toTypedArray())
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopRadar() }
    }

    val activeReading = radarState.activeReading
    val hasLiveBtSignal = activeReading != null && activeReading.zone != ProximityZone.SIGNAL_LOST

    val matchingSaved = remember(savedDevices, session.address, session.deviceName) {
        savedDevices.firstOrNull {
            (session.address != null && it.address.equals(session.address, ignoreCase = true)) ||
                it.name.equals(session.deviceName, ignoreCase = true)
        } ?: savedDevices.firstOrNull { it.lastLatitude != null && it.lastLongitude != null }
    }

    val gpsTarget = remember(livePhoneLocation, matchingSaved) {
        val from = livePhoneLocation ?: return@remember null
        val lat = matchingSaved?.lastLatitude ?: return@remember null
        val lng = matchingSaved.lastLongitude ?: return@remember null
        LastKnownLocationProvider.computeBearingToTarget(from, lat, lng)
    }

    val usingBluetoothMode = hasLiveBtSignal
    val usingGpsMode = !hasLiveBtSignal && gpsTarget != null

    // NEVER anchor onto default 0° North before compassState.headingReady is true!
    // Once CompassEngine receives real orientation + Bluetooth signal, strongestSignalHeading locks
    // immediately and dynamically updates via walking RSSI gradient & local body-shadowing sweep.
    val targetHeadingDegrees: Float? = when {
        usingBluetoothMode && compassState.headingReady -> compassState.strongestSignalHeading
        usingGpsMode && compassState.headingReady -> gpsTarget?.bearingDegrees
        else -> null
    }

    val hasArrowDirection = targetHeadingDegrees != null && compassState.sensorsAvailable && compassState.headingReady

    val rawRelativeAngle = if (targetHeadingDegrees != null) {
        ((targetHeadingDegrees - compassState.azimuthDegrees + 540f) % 360f) - 180f
    } else {
        0f
    }

    // Continuous unwrapped shortest-arc angle with 1.8° visual deadband so tiny sensor noise never shivers the arrow
    var unwrappedAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(rawRelativeAngle, hasArrowDirection) {
        if (hasArrowDirection) {
            val currentMod = ((unwrappedAngle % 360f) + 540f) % 360f - 180f
            val delta = ((rawRelativeAngle - currentMod + 540f) % 360f) - 180f
            if (abs(delta) >= 1.8f) {
                unwrappedAngle += delta
            }
        }
    }

    // Critically damped spring (dampingRatio = 1.0f -> ZERO overshoot/jitter, liquid-smooth CoreMotion feel)
    val smoothArrowAngle by animateFloatAsState(
        targetValue = unwrappedAngle,
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 240f),
        label = "precisionArrowAngle"
    )

    val rawDistanceMeters: Float? = when {
        usingBluetoothMode -> compassState.estimatedTargetDistanceMeters ?: activeReading?.estimatedDistanceMeters
        usingGpsMode -> gpsTarget?.distanceMeters
        else -> null
    }

    // Smooth displayed distance with gentle deadband so "0.8 m" doesn't flicker 0.8 <-> 0.9 five times/sec
    var distanceMeters by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(rawDistanceMeters) {
        if (rawDistanceMeters == null) {
            distanceMeters = null
        } else {
            val prev = distanceMeters
            distanceMeters = when {
                prev == null -> rawDistanceMeters
                abs(rawDistanceMeters - prev) < 0.08f -> prev
                else -> prev * 0.65f + rawDistanceMeters * 0.35f
            }
        }
    }

    // Convert arrow into the glowing "here" dot ONLY when the phone is right beside / touching the earbuds.
    // Threshold is calibrated per RF source (Connected GATT transmits ~7 dB stronger than BLE Adv).
    var isRightHere by remember { mutableStateOf(false) }
    var veryCloseConsecutiveCount by remember { mutableStateOf(0) }
    val currentFilteredRssi = activeReading?.filteredRssi
    val isGattSource = activeReading?.sourceLabel == BleRadar.SOURCE_GATT
    val enterHereDbm = if (isGattSource) -39f else -46f
    val exitHereDbm = enterHereDbm - 4f
    LaunchedEffect(currentFilteredRssi, usingBluetoothMode, activeReading?.lastSeenMs, isGattSource) {
        if (!usingBluetoothMode || currentFilteredRssi == null) {
            veryCloseConsecutiveCount = 0
            isRightHere = false
        } else if (currentFilteredRssi >= enterHereDbm) {
            veryCloseConsecutiveCount++
            if (veryCloseConsecutiveCount >= 2) {
                isRightHere = true
            }
        } else if (currentFilteredRssi < exitHereDbm) {
            veryCloseConsecutiveCount = 0
            isRightHere = false
        }
    }

    // Alignment hysteresis (enter <= 18°, exit > 24°) prevents green <-> dark background flicker at the boundary
    var isAligned by remember { mutableStateOf(false) }
    LaunchedEffect(rawRelativeAngle, hasArrowDirection) {
        if (!hasArrowDirection) {
            isAligned = false
        } else {
            val absAng = abs(rawRelativeAngle)
            if (!isAligned && absAng <= 18f) isAligned = true
            else if (isAligned && absAng > 24f) isAligned = false
        }
    }
    val isGettingClose = (usingBluetoothMode && (activeReading?.filteredRssi ?: -100f) >= -72f) ||
        (usingGpsMode && (gpsTarget?.distanceMeters ?: 999f) <= 15f)

    // Crisp Apple-style tactile haptics on directional alignment and arrival
    var wasAligned by remember { mutableStateOf(false) }
    var wasHere by remember { mutableStateOf(false) }
    LaunchedEffect(isAligned, isRightHere) {
        if (isRightHere && !wasHere) {
            onAlignmentHaptic(true)
        } else if (isAligned && !wasAligned && hasArrowDirection) {
            onAlignmentHaptic(false)
        }
        wasAligned = isAligned
        wasHere = isRightHere
    }

    // Full-screen smooth Apple Precision Green shift when pointing directly at the earphones
    val targetTopBg = when {
        isRightHere -> PrecisionHereTop
        isAligned && (usingBluetoothMode || usingGpsMode) -> PrecisionGreenTop
        isGettingClose -> PrecisionLockedTop
        else -> PrecisionCharcoalTop
    }
    val targetBottomBg = when {
        isRightHere -> PrecisionHereBottom
        isAligned && (usingBluetoothMode || usingGpsMode) -> PrecisionGreenBottom
        isGettingClose -> PrecisionLockedBottom
        else -> PrecisionCharcoalBottom
    }

    val animatedTopBg by animateColorAsState(targetTopBg, tween(450), label = "bgTop")
    val animatedBottomBg by animateColorAsState(targetBottomBg, tween(450), label = "bgBottom")

    val signalStrength = ProximityEngine.normalizedSignalMeter(activeReading?.filteredRssi)
    val animatedStrength by animateFloatAsState(
        targetValue = if (usingGpsMode) {
            (1f - ((gpsTarget?.distanceMeters ?: 50f) / 60f)).coerceIn(0.18f, 0.95f)
        } else {
            signalStrength
        },
        animationSpec = spring(dampingRatio = 0.78f),
        label = "strength"
    )

    val formattedDistance = distanceMeters?.let { ProximityEngine.formatDistance(it, useFeet) }
    val directionLabel = when {
        isRightHere -> "here"
        hasArrowDirection -> ProximityEngine.directionalPhrase(rawRelativeAngle, if (isRightHere) 0.3f else 2.0f)
        !locationServiceEnabled && !usingBluetoothMode -> "turn on GPS or move closer"
        else -> "searching for signal…"
    }

    val isSoundPlaying = activeLocateAudio != LocateAudioTarget.NONE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(animatedTopBg, animatedBottomBg)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("nearby_finder_screen")
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // TOP HEADER
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "FINDING",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.6.sp
                        ),
                        color = PureWhite.copy(alpha = 0.72f),
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = session.deviceName,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { useFeet = !useFeet },
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.28f),
                        modifier = Modifier.testTag("precision_unit_toggle")
                    ) {
                        Text(
                            text = if (useFeet) "ft" else "m",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = PureWhite,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                        )
                    }
                    IconButton(
                        onClick = onResetSweep,
                        modifier = Modifier
                            .requiredSize(40.dp)
                            .background(Color.Black.copy(alpha = 0.28f), CircleShape)
                            .testTag("precision_reset_sweep")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Recalibrate Sweep",
                            tint = PureWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // FULL-WIDTH STATUS PILL ROW (never squishes on any screen width!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.24f)
                ) {
                    Text(
                        text = when {
                            usingBluetoothMode -> {
                                val shortSrc = if (isGattSource) "Bluetooth" else "BLE Signal"
                                "$shortSrc · ${activeReading!!.filteredRssi.toInt()} dBm"
                            }
                            usingGpsMode -> "Live GPS · ±${gpsTarget!!.phoneAccuracyMeters.toInt()}m"
                            else -> "Scanning Bluetooth & GPS…"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = PureWhite.copy(alpha = 0.92f),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                if (usingBluetoothMode && compassState.lockConfidencePercent > 0) {
                    val confColor = when {
                        compassState.lockConfidencePercent >= 70 -> Color(0xFF39D98A)
                        compassState.lockConfidencePercent >= 40 -> Color(0xFFFFAD55)
                        else -> PureWhite.copy(alpha = 0.72f)
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.28f),
                        modifier = Modifier.testTag("precision_confidence_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(confColor, CircleShape)
                            )
                            Text(
                                text = "Lock ${compassState.lockConfidencePercent}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = PureWhite.copy(alpha = 0.94f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // CENTER HERO: RESPONSIVE APPLE PRECISION FINDING ARROW (never crushes header or footer!)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .testTag("precision_arrow_canvas"),
                contentAlignment = Alignment.Center
            ) {
                ApplePrecisionArrowCanvas(
                    hasArrow = hasArrowDirection,
                    isHere = isRightHere,
                    isAligned = isAligned,
                    arrowAngleDeg = smoothArrowAngle,
                    compassAzimuthDeg = compassState.azimuthDegrees,
                    signalStrength = animatedStrength,
                    lockConfidence = if (usingGpsMode) 1f else (compassState.lockConfidencePercent / 100f).coerceIn(0f, 1f),
                    modifier = Modifier
                        .fillMaxHeight(0.92f)
                        .widthIn(max = 286.dp)
                        .aspectRatio(1f)
                )
            }

            if (!locationServiceEnabled && !usingBluetoothMode) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clickable {
                            runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.GpsOff, contentDescription = null, tint = PureWhite)
                        Text(
                            text = "Location (GPS) is off. Tap to enable Location for BLE & GPS finding.",
                            style = MaterialTheme.typography.bodySmall,
                            color = PureWhite
                        )
                    }
                }
            }

            // BOTTOM-LEFT DISTANCE & DIRECTION HUD
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                if (formattedDistance != null) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = formattedDistance.first,
                            fontSize = 56.sp,
                            lineHeight = 58.sp,
                            fontWeight = FontWeight.Bold,
                            color = PureWhite,
                            modifier = Modifier.testTag("precision_distance_value")
                        )
                        Text(
                            text = formattedDistance.second,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Medium,
                            color = PureWhite.copy(alpha = 0.85f),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                } else {
                    Text(
                        text = if (isRightHere) "Nearby" else "Searching…",
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = PureWhite
                    )
                }

                Text(
                    text = directionLabel,
                    fontSize = 28.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PureWhite.copy(alpha = 0.92f),
                    modifier = Modifier.testTag("precision_direction_label")
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = buildString {
                        if (compassState.sensorsAvailable && compassState.headingReady) {
                            append(if (compassState.usingGyroscope) "Gyro " else "Compass ")
                            append("${compassState.azimuthDegrees.toInt()}° ${compassState.cardinalDirection}")
                        }
                        if (usingBluetoothMode) {
                            append(" · ${compassState.trackingHint}")
                        } else if (usingGpsMode) {
                            append(" · Guided by live phone GPS")
                        } else {
                            append(" · Turn slowly around to lock direction")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PureWhite.copy(alpha = 0.74f),
                    maxLines = 2
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // BOTTOM CIRCULAR ACTION BUTTONS (requiredSize guarantees perfect circles!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.34f),
                    modifier = Modifier
                        .requiredSize(62.dp)
                        .testTag("nearby_back_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close Precision Finder",
                            tint = PureWhite,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (isSoundPlaying) "Playing Chirp…" else "Tap to Ring",
                        style = MaterialTheme.typography.labelMedium,
                        color = PureWhite.copy(alpha = 0.82f)
                    )
                }

                Surface(
                    onClick = {
                        val next = if (isSoundPlaying) LocateAudioTarget.NONE else LocateAudioTarget.BOTH
                        onToggleLocateAudio(next)
                    },
                    shape = CircleShape,
                    color = if (isSoundPlaying) PureWhite else Color.Black.copy(alpha = 0.34f),
                    modifier = Modifier
                        .requiredSize(62.dp)
                        .testTag("precision_play_sound_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSoundPlaying) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                            contentDescription = if (isSoundPlaying) "Stop Sound" else "Play Locate Sound",
                            tint = if (isSoundPlaying) Color(0xFF159C32) else PureWhite,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApplePrecisionArrowCanvas(
    hasArrow: Boolean,
    isHere: Boolean,
    isAligned: Boolean,
    arrowAngleDeg: Float,
    compassAzimuthDeg: Float,
    signalStrength: Float,
    lockConfidence: Float,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "precisionPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ripple"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )
    val smoothConfidence by animateFloatAsState(
        targetValue = lockConfidence.coerceIn(0f, 1f),
        animationSpec = tween(400),
        label = "lockConfidenceArc"
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val outerR = size.minDimension * 0.45f

        // Subtle concentric precision rings
        drawCircle(
            color = PureWhite.copy(alpha = if (isAligned || isHere) 0.18f else 0.09f),
            radius = outerR,
            center = center,
            style = Stroke(width = 1.5.dp.toPx())
        )
        // Subtle 2D spatial lock confidence progress arc along the outer perimeter
        if (smoothConfidence > 0.05f && !isHere) {
            drawArc(
                color = PureWhite.copy(alpha = if (isAligned) 0.48f else 0.24f),
                startAngle = -90f,
                sweepAngle = 360f * smoothConfidence,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = androidx.compose.ui.geometry.Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        drawCircle(
            color = PureWhite.copy(alpha = if (isAligned || isHere) 0.11f else 0.05f),
            radius = outerR * 0.72f,
            center = center,
            style = Stroke(width = 1.2.dp.toPx())
        )

        // Subtle world-fixed compass tick marks rotating live with the gyroscope
        val tickCount = 36
        for (i in 0 until tickCount) {
            val worldAngleDeg = i * (360f / tickCount)
            val screenDeg = worldAngleDeg - compassAzimuthDeg - 90f
            val rad = Math.toRadians(screenDeg.toDouble())
            val isCardinal = i % 9 == 0
            val innerTickR = outerR - (if (isCardinal) 9.dp.toPx() else 4.5.dp.toPx())
            val start = Offset(
                center.x + (innerTickR * cos(rad)).toFloat(),
                center.y + (innerTickR * sin(rad)).toFloat()
            )
            val end = Offset(
                center.x + (outerR * cos(rad)).toFloat(),
                center.y + (outerR * sin(rad)).toFloat()
            )
            drawLine(
                color = PureWhite.copy(alpha = if (isCardinal) 0.26f else 0.10f),
                start = start,
                end = end,
                strokeWidth = if (isCardinal) 1.8.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Expanding soft radar pulse
        val rippleAlpha = (1f - pulse) * if (isAligned || isHere) 0.28f else 0.15f
        drawCircle(
            color = PureWhite.copy(alpha = rippleAlpha),
            radius = outerR * (0.24f + pulse * 0.76f),
            center = center,
            style = Stroke(width = 2.dp.toPx())
        )

        if (isHere) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(PureWhite.copy(alpha = 0.45f), Color.Transparent),
                    center = center,
                    radius = outerR * 0.82f * breathe
                ),
                radius = outerR * 0.82f * breathe,
                center = center
            )
            drawCircle(
                color = PureWhite.copy(alpha = 0.35f),
                radius = outerR * 0.44f * breathe,
                center = center
            )
            drawCircle(
                color = PureWhite,
                radius = outerR * 0.24f,
                center = center
            )
            return@Canvas
        }

        if (!hasArrow) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(PureWhite.copy(alpha = 0.32f), Color.Transparent),
                    center = center,
                    radius = outerR * 0.55f * breathe
                ),
                radius = outerR * 0.55f * breathe,
                center = center
            )
            drawCircle(
                color = PureWhite,
                radius = 18.dp.toPx() * breathe,
                center = center
            )
            return@Canvas
        }

        // Top 12 o'clock alignment notch
        val topNotch = Offset(center.x, center.y - outerR)
        drawCircle(
            color = PureWhite.copy(alpha = if (isAligned) 0.95f else 0.30f),
            radius = if (isAligned) 7.dp.toPx() else 4.dp.toPx(),
            center = topNotch
        )

        // Orbital directional dot riding smoothly along the perimeter ring
        val orbitRad = Math.toRadians((arrowAngleDeg - 90f).toDouble())
        val orbitPos = Offset(
            center.x + (outerR * cos(orbitRad)).toFloat(),
            center.y + (outerR * sin(orbitRad)).toFloat()
        )
        drawCircle(
            color = PureWhite,
            radius = 8.dp.toPx(),
            center = orbitPos
        )
        if (isAligned) {
            drawCircle(
                color = PureWhite.copy(alpha = 0.35f),
                radius = 16.dp.toPx(),
                center = orbitPos
            )
        }

        // Exact Apple Find My bold pure-white Precision Arrow
        val arrowScale = 0.94f + (signalStrength * 0.14f)
        val arrowHeight = outerR * 1.14f * arrowScale
        val halfH = arrowHeight * 0.5f
        val headWidth = arrowHeight * 0.56f
        val shaftHalfW = arrowHeight * 0.135f
        val headBaseY = center.y - halfH + arrowHeight * 0.44f
        val shaftBottomY = center.y + halfH
        val tipY = center.y - halfH

        rotate(degrees = arrowAngleDeg, pivot = center) {
            if (isAligned) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(PureWhite.copy(alpha = 0.25f), Color.Transparent),
                        center = center,
                        radius = outerR * 0.78f
                    ),
                    radius = outerR * 0.78f,
                    center = center
                )
            }

            val arrowPath = Path().apply {
                moveTo(center.x, tipY)
                lineTo(center.x + headWidth * 0.5f, headBaseY)
                lineTo(center.x + shaftHalfW, headBaseY)
                lineTo(center.x + shaftHalfW, shaftBottomY)
                lineTo(center.x - shaftHalfW, shaftBottomY)
                lineTo(center.x - shaftHalfW, headBaseY)
                lineTo(center.x - headWidth * 0.5f, headBaseY)
                close()
            }

            drawPath(
                path = arrowPath,
                color = Color.Black.copy(alpha = 0.12f),
                style = Stroke(
                    width = 16.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            drawPath(
                path = arrowPath,
                color = PureWhite,
                style = Stroke(
                    width = 12.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            drawPath(
                path = arrowPath,
                color = PureWhite
            )
        }
    }
}
