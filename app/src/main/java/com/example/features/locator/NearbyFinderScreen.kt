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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
import com.example.locator.ComponentTrackSnapshot
import com.example.locator.FinderTargetMode
import com.example.locator.LastKnownLocationProvider
import com.example.locator.MultiTargetFinderState
import com.example.locator.PhoneLocationPoint
import com.example.locator.ProximityEngine
import com.example.locator.ProximityZone
import com.example.locator.TrackedComponent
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

private val LeftBudArrowColor = Color(0xFF7CE8FF)
private val RightBudArrowColor = Color(0xFF38B6FF)
private val CaseArrowColor = Color(0xFFFFB340)

private data class RenderedArrowVector(
    val component: TrackedComponent,
    val angleDeg: Float,
    val color: Color,
    val badge: String,
    val confidence: Float
)

/**
 * Apple Find My-style real-time Multi-Target Precision Finding screen.
 * Supports:
 * - Multi-direction mode (`All` = Left Bud + Right Bud + Charging Case, `Buds` = Earbuds only ignoring Case)
 * - Automatic arrow removal as soon as any piece is found right beside the phone (or tapped as Found)
 * - Single-target manual focus (`L`, `R`, `Case`) with automatic Left/Right stereo Ring routing
 */
@Composable
fun NearbyFinderScreen(
    session: ActiveDeviceSession,
    savedDevices: List<SavedDeviceEntity>,
    radarState: BleRadarState,
    compassState: CompassHeadingState,
    multiTargetState: MultiTargetFinderState,
    livePhoneLocation: PhoneLocationPoint?,
    locationServiceEnabled: Boolean,
    activeLocateAudio: LocateAudioTarget,
    permissions: PermissionSnapshot,
    onRefreshPermissions: () -> Unit,
    onStartRadar: () -> Unit,
    onStopRadar: () -> Unit,
    onResetSweep: () -> Unit,
    onSelectTargetMode: (FinderTargetMode) -> Unit,
    onToggleComponentFound: (TrackedComponent) -> Unit,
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

    val selectedMode = multiTargetState.selectedMode
    val isMultiMode = selectedMode == FinderTargetMode.ALL || selectedMode == FinderTargetMode.BUDS_ONLY
    val activeComponents = multiTargetState.activeComponentsForMode()
    val detectedActiveComponents = activeComponents.filter { it.isDetected }
    val visibleArrows = multiTargetState.visibleArrowTargets()

    // Primary focal component for HUD distance/direction/background color:
    // Nearest unfound arrow target, or fallback to nearest detected selected component.
    val primaryComponent: ComponentTrackSnapshot? =
        visibleArrows.minByOrNull { it.distanceMeters ?: 999f }
            ?: detectedActiveComponents.minByOrNull { it.distanceMeters ?: 999f }

    val activeReading = radarState.activeReading
    val hasLiveBtSignal = primaryComponent != null ||
        (selectedMode != FinderTargetMode.CHARGING_CASE && activeReading != null && activeReading.zone != ProximityZone.SIGNAL_LOST)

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

    // Smoothly track independent unwrapped real-time gyro angles for L, R, Case, and GPS fallback
    val smoothLeftAngle = rememberSmoothRelativeAngle(
        targetBearing = multiTargetState.leftBud.bearingDegrees,
        azimuthDegrees = compassState.azimuthDegrees,
        active = multiTargetState.leftBud.shouldShowArrow && compassState.sensorsAvailable && compassState.headingReady
    )
    val smoothRightAngle = rememberSmoothRelativeAngle(
        targetBearing = multiTargetState.rightBud.bearingDegrees,
        azimuthDegrees = compassState.azimuthDegrees,
        active = multiTargetState.rightBud.shouldShowArrow && compassState.sensorsAvailable && compassState.headingReady
    )
    val smoothCaseAngle = rememberSmoothRelativeAngle(
        targetBearing = multiTargetState.chargingCase.bearingDegrees,
        azimuthDegrees = compassState.azimuthDegrees,
        active = multiTargetState.chargingCase.shouldShowArrow && compassState.sensorsAvailable && compassState.headingReady
    )

    val fallbackTargetHeading: Float? = when {
        usingBluetoothMode && primaryComponent?.bearingDegrees != null && compassState.headingReady -> primaryComponent.bearingDegrees
        usingBluetoothMode && selectedMode != FinderTargetMode.CHARGING_CASE && compassState.headingReady -> compassState.strongestSignalHeading
        usingGpsMode && compassState.headingReady -> gpsTarget?.bearingDegrees
        else -> null
    }
    val hasPrimaryDirection = fallbackTargetHeading != null && compassState.sensorsAvailable && compassState.headingReady
    val smoothPrimaryAngle = rememberSmoothRelativeAngle(
        targetBearing = fallbackTargetHeading,
        azimuthDegrees = compassState.azimuthDegrees,
        active = hasPrimaryDirection
    )

    // Build live visible arrow vectors (arrows automatically vanish once a component isFoundNearby or manuallyMarkedFound!)
    val renderedVectors: List<RenderedArrowVector> = if (usingBluetoothMode && compassState.sensorsAvailable && compassState.headingReady) {
        visibleArrows.map { snap ->
            when (snap.component) {
                TrackedComponent.LEFT_BUD -> RenderedArrowVector(
                    component = TrackedComponent.LEFT_BUD,
                    angleDeg = smoothLeftAngle,
                    color = LeftBudArrowColor,
                    badge = "L",
                    confidence = snap.confidencePercent / 100f
                )
                TrackedComponent.RIGHT_BUD -> RenderedArrowVector(
                    component = TrackedComponent.RIGHT_BUD,
                    angleDeg = smoothRightAngle,
                    color = RightBudArrowColor,
                    badge = "R",
                    confidence = snap.confidencePercent / 100f
                )
                TrackedComponent.CHARGING_CASE -> RenderedArrowVector(
                    component = TrackedComponent.CHARGING_CASE,
                    angleDeg = smoothCaseAngle,
                    color = CaseArrowColor,
                    badge = "C",
                    confidence = snap.confidencePercent / 100f
                )
            }
        }
    } else {
        emptyList()
    }

    val rawPrimaryRelativeAngle = if (fallbackTargetHeading != null) {
        ((fallbackTargetHeading - compassState.azimuthDegrees + 540f) % 360f) - 180f
    } else {
        0f
    }

    val rawDistanceMeters: Float? = when {
        primaryComponent?.distanceMeters != null -> primaryComponent.distanceMeters
        usingBluetoothMode && selectedMode != FinderTargetMode.CHARGING_CASE ->
            compassState.estimatedTargetDistanceMeters ?: activeReading?.estimatedDistanceMeters
        usingGpsMode -> gpsTarget?.distanceMeters
        else -> null
    }

    var distanceMeters by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(rawDistanceMeters, selectedMode) {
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

    val isRightHere = multiTargetState.allSelectedFound

    // Fire crisp arrival haptic whenever ANY individual piece newly transitions to Found nearby!
    var prevFoundMask by remember { mutableStateOf(0) }
    val currentFoundMask = (if (multiTargetState.leftBud.isFoundNearby) 1 else 0) or
        (if (multiTargetState.rightBud.isFoundNearby) 2 else 0) or
        (if (multiTargetState.chargingCase.isFoundNearby) 4 else 0)
    LaunchedEffect(currentFoundMask) {
        if ((currentFoundMask and prevFoundMask.inv()) != 0) {
            onAlignmentHaptic(true)
        }
        prevFoundMask = currentFoundMask
    }

    // Alignment hysteresis (enter <= 18°, exit > 24°) on the primary target arrow
    var isAligned by remember { mutableStateOf(false) }
    LaunchedEffect(rawPrimaryRelativeAngle, hasPrimaryDirection, isRightHere) {
        if (!hasPrimaryDirection || isRightHere) {
            isAligned = false
        } else {
            val absAng = abs(rawPrimaryRelativeAngle)
            if (!isAligned && absAng <= 18f) isAligned = true
            else if (isAligned && absAng > 24f) isAligned = false
        }
    }

    var wasAligned by remember { mutableStateOf(false) }
    LaunchedEffect(isAligned, hasPrimaryDirection) {
        if (isAligned && !wasAligned && hasPrimaryDirection) {
            onAlignmentHaptic(false)
        }
        wasAligned = isAligned
    }

    val displayRssi = primaryComponent?.rssiDbm
        ?: if (selectedMode != FinderTargetMode.CHARGING_CASE) activeReading?.filteredRssi else null
    val isGettingClose = (usingBluetoothMode && (displayRssi ?: -100f) >= -72f) ||
        (usingGpsMode && (gpsTarget?.distanceMeters ?: 999f) <= 15f)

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

    val signalStrength = ProximityEngine.normalizedSignalMeter(displayRssi)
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
        isRightHere -> if (isMultiMode) "all here" else "here"
        hasPrimaryDirection -> {
            val phrase = ProximityEngine.directionalPhrase(rawPrimaryRelativeAngle, 2.0f)
            if (isMultiMode && visibleArrows.size > 1 && primaryComponent != null) {
                "${primaryComponent.component.shortBadge}: $phrase"
            } else {
                phrase
            }
        }
        selectedMode == FinderTargetMode.CHARGING_CASE && !multiTargetState.chargingCase.isDetected -> "open case lid briefly"
        !locationServiceEnabled && !usingBluetoothMode -> "turn on GPS or move closer"
        else -> "searching for signal…"
    }

    val isSoundPlaying = activeLocateAudio != LocateAudioTarget.NONE
    val ringTargetForMode = when (selectedMode) {
        FinderTargetMode.LEFT_BUD -> LocateAudioTarget.LEFT
        FinderTargetMode.RIGHT_BUD -> LocateAudioTarget.RIGHT
        else -> LocateAudioTarget.BOTH
    }
    val ringLabel = when {
        isSoundPlaying -> "Playing Chirp…"
        selectedMode == FinderTargetMode.LEFT_BUD -> "Ring Left Bud"
        selectedMode == FinderTargetMode.RIGHT_BUD -> "Ring Right Bud"
        else -> "Tap to Ring"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(animatedTopBg, animatedBottomBg)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 22.dp, vertical = 12.dp)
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
                        text = "FINDING · ${selectedMode.label.uppercase()}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.4.sp
                        ),
                        color = PureWhite.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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

            // 5-WAY TARGET SELECTOR BAR (All | Buds | L | R | Case)
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.30f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("precision_target_selector")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    FinderTargetMode.entries.forEach { mode ->
                        val isSelected = selectedMode == mode
                        Surface(
                            onClick = { onSelectTargetMode(mode) },
                            shape = RoundedCornerShape(50),
                            color = if (isSelected) PureWhite else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("precision_mode_${mode.name.lowercase()}")
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.shortLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) Color(0xFF0A140D) else PureWhite.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // COMPACT LIVE COMPONENT CHIPS (in Multi-Direction All / Buds mode) OR SINGLE STATUS PILLS
            if (isMultiMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeComponents.forEach { comp ->
                        val accent = when (comp.component) {
                            TrackedComponent.LEFT_BUD -> LeftBudArrowColor
                            TrackedComponent.RIGHT_BUD -> RightBudArrowColor
                            TrackedComponent.CHARGING_CASE -> CaseArrowColor
                        }
                        MultiTargetMiniChip(
                            snapshot = comp,
                            accentColor = accent,
                            useFeet = useFeet,
                            onClick = { onToggleComponentFound(comp.component) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.24f)
                    ) {
                        val singleSnap = activeComponents.firstOrNull()
                        val srcText = when {
                            singleSnap != null && singleSnap.isDetected -> {
                                val shortSrc = when (singleSnap.sourceLabel) {
                                    BleRadar.SOURCE_GATT -> "Bud Link"
                                    BleRadar.SOURCE_CASE_BLE -> "Case BLE"
                                    else -> "BLE Signal"
                                }
                                "$shortSrc · ${singleSnap.rssiDbm?.toInt()} dBm"
                            }
                            usingGpsMode -> "Live GPS · ±${gpsTarget!!.phoneAccuracyMeters.toInt()}m"
                            selectedMode == FinderTargetMode.CHARGING_CASE -> "Waiting for Case BLE…"
                            else -> "Scanning Bluetooth…"
                        }
                        Text(
                            text = srcText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = PureWhite.copy(alpha = 0.92f),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    val confPct = primaryComponent?.confidencePercent ?: compassState.lockConfidencePercent
                    if (usingBluetoothMode && confPct > 0) {
                        val confColor = when {
                            confPct >= 70 -> Color(0xFF39D98A)
                            confPct >= 40 -> Color(0xFFFFAD55)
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
                                    text = "Lock $confPct%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = PureWhite.copy(alpha = 0.94f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            // CENTER HERO: MULTI-DIRECTION (UP TO 3 ARROWS) OR SINGLE APPLE PRECISION ARROW
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .testTag("precision_arrow_canvas"),
                contentAlignment = Alignment.Center
            ) {
                ApplePrecisionArrowCanvas(
                    renderedVectors = renderedVectors,
                    sharesSingleTwsRadio = multiTargetState.sharesSingleTwsRadio,
                    hasFallbackArrow = hasPrimaryDirection && renderedVectors.isEmpty(),
                    fallbackAngleDeg = smoothPrimaryAngle,
                    isHere = isRightHere,
                    isAligned = isAligned,
                    isMultiMode = isMultiMode,
                    compassAzimuthDeg = compassState.azimuthDegrees,
                    signalStrength = animatedStrength,
                    lockConfidence = when {
                        usingGpsMode -> 1f
                        primaryComponent != null -> (primaryComponent.confidencePercent / 100f).coerceIn(0f, 1f)
                        else -> (compassState.lockConfidencePercent / 100f).coerceIn(0f, 1f)
                    },
                    modifier = Modifier
                        .fillMaxHeight(0.92f)
                        .widthIn(max = 282.dp)
                        .aspectRatio(1f)
                )
            }

            if (!locationServiceEnabled && !usingBluetoothMode) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clickable {
                            runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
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
                            fontSize = 52.sp,
                            lineHeight = 54.sp,
                            fontWeight = FontWeight.Bold,
                            color = PureWhite,
                            modifier = Modifier.testTag("precision_distance_value")
                        )
                        Text(
                            text = formattedDistance.second,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Medium,
                            color = PureWhite.copy(alpha = 0.85f),
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                    }
                } else {
                    Text(
                        text = if (isRightHere) "Found" else "Searching…",
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold,
                        color = PureWhite
                    )
                }

                Text(
                    text = directionLabel,
                    fontSize = 26.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PureWhite.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("precision_direction_label")
                )

                Spacer(modifier = Modifier.height(5.dp))

                Text(
                    text = buildString {
                        if (compassState.sensorsAvailable && compassState.headingReady) {
                            append(if (compassState.usingGyroscope) "Gyro " else "Compass ")
                            append("${compassState.azimuthDegrees.toInt()}° ${compassState.cardinalDirection} · ")
                        }
                        append(multiTargetState.statusNote)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PureWhite.copy(alpha = 0.76f),
                    maxLines = 2
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // BOTTOM CIRCULAR ACTION BUTTONS (requiredSize guarantees perfect circles!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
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
                        text = ringLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = PureWhite.copy(alpha = 0.85f)
                    )
                }

                Surface(
                    onClick = {
                        val next = if (isSoundPlaying) LocateAudioTarget.NONE else ringTargetForMode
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
                            contentDescription = if (isSoundPlaying) "Stop Sound" else ringLabel,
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
private fun MultiTargetMiniChip(
    snapshot: ComponentTrackSnapshot,
    accentColor: Color,
    useFeet: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isFound = snapshot.isFoundNearby || snapshot.manuallyMarkedFound
    val valueText = when {
        isFound -> "Found"
        snapshot.isDetected && snapshot.distanceMeters != null -> {
            val d = ProximityEngine.formatDistance(snapshot.distanceMeters, useFeet)
            "${d.first}${d.second}"
        }
        snapshot.isDetected -> "${snapshot.rssiDbm?.toInt()}dB"
        else -> "—"
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (isFound) Color(0xFF195E2C).copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.28f),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isFound -> Color(0xFF39D98A).copy(alpha = 0.85f)
                snapshot.isDetected -> accentColor.copy(alpha = 0.65f)
                else -> PureWhite.copy(alpha = 0.14f)
            }
        ),
        modifier = modifier.testTag("precision_chip_${snapshot.component.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isFound) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Found",
                    tint = Color(0xFF6EF5A8),
                    modifier = Modifier.size(12.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(
                            if (snapshot.isDetected) accentColor else PureWhite.copy(alpha = 0.35f),
                            CircleShape
                        )
                )
            }
            Spacer(modifier = Modifier.size(5.dp))
            Text(
                text = "${snapshot.component.shortBadge} · $valueText",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isFound) Color(0xFFD6FFE6) else PureWhite.copy(alpha = if (snapshot.isDetected) 0.95f else 0.55f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun rememberSmoothRelativeAngle(
    targetBearing: Float?,
    azimuthDegrees: Float,
    active: Boolean
): Float {
    val rawRelative = if (targetBearing != null) {
        ((targetBearing - azimuthDegrees + 540f) % 360f) - 180f
    } else {
        0f
    }
    var unwrapped by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(rawRelative, active) {
        if (active) {
            val currentMod = ((unwrapped % 360f) + 540f) % 360f - 180f
            val delta = ((rawRelative - currentMod + 540f) % 360f) - 180f
            if (abs(delta) >= 1.8f) {
                unwrapped += delta
            }
        }
    }
    val smooth by animateFloatAsState(
        targetValue = unwrapped,
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 240f),
        label = "smoothTargetAngle"
    )
    return smooth
}

@Composable
private fun ApplePrecisionArrowCanvas(
    renderedVectors: List<RenderedArrowVector>,
    sharesSingleTwsRadio: Boolean,
    hasFallbackArrow: Boolean,
    fallbackAngleDeg: Float,
    isHere: Boolean,
    isAligned: Boolean,
    isMultiMode: Boolean,
    compassAzimuthDeg: Float,
    signalStrength: Float,
    lockConfidence: Float,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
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
        val outerR = size.minDimension * 0.44f

        // Subtle concentric precision rings
        drawCircle(
            color = PureWhite.copy(alpha = if (isAligned || isHere) 0.18f else 0.09f),
            radius = outerR,
            center = center,
            style = Stroke(width = 1.5.dp.toPx())
        )
        if (smoothConfidence > 0.05f && !isHere) {
            drawArc(
                color = PureWhite.copy(alpha = if (isAligned) 0.48f else 0.24f),
                startAngle = -90f,
                sweepAngle = 360f * smoothConfidence,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = Size(outerR * 2f, outerR * 2f),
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
            val innerTickR = outerR - (if (isCardinal) 8.5.dp.toPx() else 4.dp.toPx())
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

        // Arrived: Glowing "here" dot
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

        // No locked direction yet: Breathing search dot
        if (renderedVectors.isEmpty() && !hasFallbackArrow) {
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
        drawCircle(
            color = PureWhite.copy(alpha = if (isAligned) 0.95f else 0.30f),
            radius = if (isAligned) 6.5.dp.toPx() else 3.8.dp.toPx(),
            center = Offset(center.x, center.y - outerR)
        )

        // Check whether Left and Right share 1 TWS radio at identical bearings
        val leftVec = renderedVectors.firstOrNull { it.component == TrackedComponent.LEFT_BUD }
        val rightVec = renderedVectors.firstOrNull { it.component == TrackedComponent.RIGHT_BUD }
        val caseVec = renderedVectors.firstOrNull { it.component == TrackedComponent.CHARGING_CASE }
        val budsMerged = sharesSingleTwsRadio && leftVec != null && rightVec != null &&
            abs((((leftVec.angleDeg - rightVec.angleDeg) + 540f) % 360f) - 180f) < 10f

        // Decide whether we are drawing 1 heroic full-size Apple arrow or multiple distinct arrows
        val distinctArrowCount = when {
            renderedVectors.isEmpty() -> 1
            budsMerged -> 1 + (if (caseVec != null) 1 else 0)
            else -> renderedVectors.size
        }

        if (distinctArrowCount == 1) {
            val singleVec = renderedVectors.firstOrNull()
            val angle = singleVec?.angleDeg ?: fallbackAngleDeg
            val arrowColor = when {
                singleVec == null -> PureWhite
                singleVec.component == TrackedComponent.CHARGING_CASE && !isMultiMode -> PureWhite
                isMultiMode && !budsMerged -> singleVec.color
                else -> PureWhite
            }

            if (budsMerged) {
                drawOrbitalBadge(center, outerR, angle - 11f, LeftBudArrowColor, "L", textMeasurer)
                drawOrbitalBadge(center, outerR, angle + 11f, RightBudArrowColor, "R", textMeasurer)
            } else if (singleVec != null) {
                drawOrbitalBadge(
                    center = center,
                    outerR = outerR,
                    angleDeg = angle,
                    badgeColor = if (isMultiMode) singleVec.color else PureWhite,
                    label = if (isMultiMode) singleVec.badge else "",
                    textMeasurer = textMeasurer,
                    alignedGlow = isAligned
                )
            } else {
                drawOrbitalBadge(center, outerR, angle, PureWhite, "", textMeasurer, alignedGlow = isAligned)
            }

            drawHeroAppleArrow(
                center = center,
                outerR = outerR,
                angleDeg = angle,
                color = arrowColor,
                signalStrength = signalStrength,
                isAligned = isAligned
            )
            return@Canvas
        }

        // MULTI-DIRECTION RADAR: Draw 2 or 3 distinct color-coded directional arrows simultaneously!
        // Subtle center hub anchor
        drawCircle(
            color = PureWhite.copy(alpha = 0.22f),
            radius = 12.dp.toPx(),
            center = center
        )

        if (budsMerged && leftVec != null) {
            // Draw combined L+R Bud arrow + separate Case arrow
            drawMultiVectorArrow(center, outerR, leftVec.angleDeg, PureWhite, isPrimary = true)
            drawOrbitalBadge(center, outerR, leftVec.angleDeg - 11f, LeftBudArrowColor, "L", textMeasurer)
            drawOrbitalBadge(center, outerR, leftVec.angleDeg + 11f, RightBudArrowColor, "R", textMeasurer)
            if (caseVec != null) {
                drawMultiVectorArrow(center, outerR, caseVec.angleDeg, caseVec.color, isPrimary = false)
                drawOrbitalBadge(center, outerR, caseVec.angleDeg, caseVec.color, "C", textMeasurer)
            }
        } else {
            // Draw each independent component vector (Case first so L/R crisp arrows layer cleanly)
            val ordered = listOfNotNull(caseVec, rightVec, leftVec)
            ordered.forEachIndexed { idx, vec ->
                drawMultiVectorArrow(
                    center = center,
                    outerR = outerR,
                    angleDeg = vec.angleDeg,
                    color = vec.color,
                    isPrimary = idx == ordered.lastIndex
                )
                drawOrbitalBadge(
                    center = center,
                    outerR = outerR,
                    angleDeg = vec.angleDeg,
                    badgeColor = vec.color,
                    label = vec.badge,
                    textMeasurer = textMeasurer
                )
            }
        }

        drawCircle(
            color = PureWhite,
            radius = 5.5.dp.toPx(),
            center = center
        )
    }
}

private fun DrawScope.drawHeroAppleArrow(
    center: Offset,
    outerR: Float,
    angleDeg: Float,
    color: Color,
    signalStrength: Float,
    isAligned: Boolean
) {
    val arrowScale = 0.94f + (signalStrength * 0.14f)
    val arrowHeight = outerR * 1.14f * arrowScale
    val halfH = arrowHeight * 0.5f
    val headWidth = arrowHeight * 0.56f
    val shaftHalfW = arrowHeight * 0.135f
    val headBaseY = center.y - halfH + arrowHeight * 0.44f
    val shaftBottomY = center.y + halfH
    val tipY = center.y - halfH

    rotate(degrees = angleDeg, pivot = center) {
        if (isAligned) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.25f), Color.Transparent),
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
            color = Color.Black.copy(alpha = 0.14f),
            style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = arrowPath,
            color = color,
            style = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(path = arrowPath, color = color)
    }
}

private fun DrawScope.drawMultiVectorArrow(
    center: Offset,
    outerR: Float,
    angleDeg: Float,
    color: Color,
    isPrimary: Boolean
) {
    val tipDist = outerR * (if (isPrimary) 0.78f else 0.70f)
    val headLen = outerR * 0.25f
    val headHalfW = outerR * 0.14f
    val shaftHalfW = outerR * 0.045f
    val startY = center.y - outerR * 0.06f
    val tipY = center.y - tipDist
    val headBaseY = tipY + headLen

    rotate(degrees = angleDeg, pivot = center) {
        val path = Path().apply {
            moveTo(center.x, tipY)
            lineTo(center.x + headHalfW, headBaseY)
            lineTo(center.x + shaftHalfW, headBaseY)
            lineTo(center.x + shaftHalfW, startY)
            lineTo(center.x - shaftHalfW, startY)
            lineTo(center.x - shaftHalfW, headBaseY)
            lineTo(center.x - headHalfW, headBaseY)
            close()
        }

        drawPath(
            path = path,
            color = Color.Black.copy(alpha = 0.22f),
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(path = path, color = color)
    }
}

private fun DrawScope.drawOrbitalBadge(
    center: Offset,
    outerR: Float,
    angleDeg: Float,
    badgeColor: Color,
    label: String,
    textMeasurer: TextMeasurer,
    alignedGlow: Boolean = false
) {
    val rad = Math.toRadians((angleDeg - 90f).toDouble())
    val pos = Offset(
        center.x + (outerR * cos(rad)).toFloat(),
        center.y + (outerR * sin(rad)).toFloat()
    )
    if (alignedGlow) {
        drawCircle(
            color = badgeColor.copy(alpha = 0.35f),
            radius = 16.dp.toPx(),
            center = pos
        )
    }
    val radius = if (label.isNotEmpty()) 12.dp.toPx() else 8.dp.toPx()
    drawCircle(color = Color.Black.copy(alpha = 0.35f), radius = radius + 1.5.dp.toPx(), center = pos)
    drawCircle(color = badgeColor, radius = radius, center = pos)

    if (label.isNotEmpty()) {
        val measured = textMeasurer.measure(
            text = label,
            style = TextStyle(
                color = Color(0xFF07110B),
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold
            )
        )
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(
                pos.x - measured.size.width / 2f,
                pos.y - measured.size.height / 2f
            )
        )
    }
}
