package com.example.features.locator

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.LocateAudioTarget
import com.example.core.database.SavedDeviceEntity
import com.example.core.permissions.PermissionManager
import com.example.core.permissions.PermissionSnapshot
import com.example.deviceengine.ActiveDeviceSession
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.ui.components.BazzCard
import com.example.ui.components.BazzSectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.AppleGreen
import com.example.ui.theme.AppleOrange
import com.example.ui.theme.AppleRed
import com.example.ui.theme.DarkCardSurface
import com.example.ui.theme.DarkElevatedSurface
import com.example.ui.theme.MutedGray
import com.example.ui.theme.OledBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.DarkHairline
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun LocateScreen(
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
    onCaptureLocationNow: () -> Unit,
    onSelectBeacon: (String) -> Unit,
    onSelectTargetMode: (FinderTargetMode) -> Unit,
    onToggleComponentFound: (TrackedComponent) -> Unit,
    onOpenNearbyFinder: () -> Unit,
    onOpenLastKnownLocation: () -> Unit,
    onToggleLocateAudio: (LocateAudioTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
        onStartRadar()
    }

    // Automatically start live Bluetooth RSSI + GPS scanning when opening Locate if permissions are granted
    LaunchedEffect(permissions.allBluetoothGranted) {
        if (permissions.allBluetoothGranted && !radarState.isScanning) {
            onStartRadar()
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopRadar() }
    }

    val active = radarState.activeReading
    val hasLiveSignal = active != null && active.zone != ProximityZone.SIGNAL_LOST
    val zone = active?.zone ?: ProximityZone.SIGNAL_LOST
    val zoneColor = when (zone) {
        ProximityZone.VERY_CLOSE -> AppleGreen
        ProximityZone.NEARBY -> AppleBlue
        ProximityZone.GETTING_FARTHER -> AppleOrange
        ProximityZone.WEAK_SIGNAL -> AppleOrange
        ProximityZone.SIGNAL_LOST -> MutedGray
    }

    val matchingSaved = savedDevices.firstOrNull {
        (session.address != null && it.address.equals(session.address, ignoreCase = true)) ||
            it.name.equals(session.deviceName, ignoreCase = true)
    } ?: savedDevices.firstOrNull { it.lastLatitude != null && it.lastLongitude != null }

    val gpsTarget = if (livePhoneLocation != null && matchingSaved?.lastLatitude != null && matchingSaved.lastLongitude != null) {
        LastKnownLocationProvider.computeBearingToTarget(
            livePhoneLocation,
            matchingSaved.lastLatitude,
            matchingSaved.lastLongitude
        )
    } else null

    val miniTargetHeading = when {
        hasLiveSignal -> compassState.strongestSignalHeading
        gpsTarget != null -> gpsTarget.bearingDegrees
        else -> null
    }
    val miniRelativeAngle = miniTargetHeading?.let {
        ((it - compassState.azimuthDegrees + 540f) % 360f) - 180f
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag("locate_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BazzSectionHeader(
            title = "Find My Earbuds",
            subtitle = session.deviceName,
            trailing = {
                StatusPill(
                    label = when {
                        hasLiveSignal -> "Live Signal"
                        radarState.isScanning -> "Scanning"
                        else -> "Standby"
                    },
                    dotColor = if (hasLiveSignal) AppleGreen else if (radarState.isScanning) AppleBlue else MutedGray
                )
            }
        )

        // HERO PRECISION FINDING ARROW LAUNCHER CARD
        Surface(
            onClick = onOpenNearbyFinder,
            shape = RoundedCornerShape(24.dp),
            color = if (hasLiveSignal) Color(0xFF15381F) else DarkCardSurface,
            border = BorderStroke(
                1.dp,
                if (hasLiveSignal) AppleGreen.copy(alpha = 0.65f) else DarkHairline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("open_nearby_finder_button")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Live mini Apple-style Precision Arrow preview badge
                Box(
                    modifier = Modifier.size(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            color = if (hasLiveSignal || gpsTarget != null) AppleGreen else DarkElevatedSurface,
                            radius = size.minDimension * 0.48f,
                            center = c
                        )
                        val angle = miniRelativeAngle ?: 0f
                        rotate(degrees = angle, pivot = c) {
                            val r = size.minDimension * 0.28f
                            val p = Path().apply {
                                moveTo(c.x, c.y - r)
                                lineTo(c.x + r * 0.65f, c.y + r * 0.1f)
                                lineTo(c.x + r * 0.22f, c.y + r * 0.1f)
                                lineTo(c.x + r * 0.22f, c.y + r * 0.85f)
                                lineTo(c.x - r * 0.22f, c.y + r * 0.85f)
                                lineTo(c.x - r * 0.22f, c.y + r * 0.1f)
                                lineTo(c.x - r * 0.65f, c.y + r * 0.1f)
                                close()
                            }
                            drawPath(p, color = PureWhite, style = Stroke(width = 3.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
                            drawPath(p, color = PureWhite)
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Precision Arrow Finder",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = when {
                            hasLiveSignal -> {
                                val dist = ProximityEngine.formatDistance(active!!.estimatedDistanceMeters)
                                "${multiTargetState.selectedMode.label} · ~${dist.first} ${dist.second} · ${active.filteredRssi.toInt()} dBm"
                            }
                            gpsTarget != null -> {
                                val dist = ProximityEngine.formatDistance(gpsTarget.distanceMeters)
                                "${dist.first} ${dist.second} to saved spot · Tap for live GPS arrow"
                            }
                            else -> "Multi-direction 3-arrow radar for Left Bud, Right Bud & Case"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasLiveSignal) PureWhite.copy(alpha = 0.85f) else MutedGray
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.Navigation,
                    contentDescription = "Open Precision Finder",
                    tint = if (hasLiveSignal) AppleGreen else PureWhite,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // SELECT WHAT TO FIND: ALL (3) / BUDS ONLY / LEFT / RIGHT / CASE
        BazzCard(containerColor = DarkCardSurface) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Select What to Find",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = PureWhite
                    )
                    Text(
                        text = multiTargetState.statusNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedGray,
                        maxLines = 2
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 5-way compact target filter selector (All | Buds | L | R | Case)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DarkElevatedSurface,
                border = BorderStroke(1.dp, DarkHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FinderTargetMode.entries.forEach { mode ->
                        val selected = multiTargetState.selectedMode == mode
                        Surface(
                            onClick = { onSelectTargetMode(mode) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) PureWhite else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("locate_mode_${mode.name.lowercase()}")
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.shortLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) OledBlack else PureWhite.copy(alpha = 0.82f),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Live 3-piece status tiles (Left Bud, Right Bud, Charging Case)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocateComponentStatusTile(
                    snapshot = multiTargetState.leftBud,
                    accentColor = Color(0xFF7CE8FF),
                    highlighted = multiTargetState.selectedMode in listOf(
                        FinderTargetMode.ALL,
                        FinderTargetMode.BUDS_ONLY,
                        FinderTargetMode.LEFT_BUD
                    ),
                    onClick = { onSelectTargetMode(FinderTargetMode.LEFT_BUD) },
                    onToggleFound = { onToggleComponentFound(TrackedComponent.LEFT_BUD) },
                    modifier = Modifier.weight(1f)
                )
                LocateComponentStatusTile(
                    snapshot = multiTargetState.rightBud,
                    accentColor = Color(0xFF38B6FF),
                    highlighted = multiTargetState.selectedMode in listOf(
                        FinderTargetMode.ALL,
                        FinderTargetMode.BUDS_ONLY,
                        FinderTargetMode.RIGHT_BUD
                    ),
                    onClick = { onSelectTargetMode(FinderTargetMode.RIGHT_BUD) },
                    onToggleFound = { onToggleComponentFound(TrackedComponent.RIGHT_BUD) },
                    modifier = Modifier.weight(1f)
                )
                LocateComponentStatusTile(
                    snapshot = multiTargetState.chargingCase,
                    accentColor = Color(0xFFFFB340),
                    highlighted = multiTargetState.selectedMode in listOf(
                        FinderTargetMode.ALL,
                        FinderTargetMode.CHARGING_CASE
                    ),
                    onClick = { onSelectTargetMode(FinderTargetMode.CHARGING_CASE) },
                    onToggleFound = { onToggleComponentFound(TrackedComponent.CHARGING_CASE) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // System GPS off alert banner
        if (!locationServiceEnabled) {
            Surface(
                onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                },
                shape = RoundedCornerShape(16.dp),
                color = AppleOrange.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, AppleOrange.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.GpsOff, contentDescription = null, tint = AppleOrange)
                    Text(
                        text = "Phone Location (GPS) is turned off. Tap to turn on Location so BLE scanning and GPS spots work.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PureWhite
                    )
                }
            }
        }

        // LIVE SIGNAL RADAR CARD
        BazzCard(containerColor = DarkCardSurface) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp),
                contentAlignment = Alignment.Center
            ) {
                BleRadarCanvas(
                    isScanning = radarState.isScanning || hasLiveSignal,
                    normalizedStrength = ProximityEngine.normalizedSignalMeter(active?.filteredRssi),
                    accentColor = zoneColor,
                    modifier = Modifier.fillMaxSize()
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (hasLiveSignal) {
                            val d = ProximityEngine.formatDistance(active!!.estimatedDistanceMeters)
                            "${d.first} ${d.second}"
                        } else {
                            zone.label
                        },
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                    Text(
                        text = active?.let { "${it.filteredRssi.toInt()} dBm · ${it.sourceLabel}" }
                            ?: "Searching Bluetooth…",
                        style = MaterialTheme.typography.bodySmall,
                        color = zoneColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (hasLiveSignal) zone.guidance else radarState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MutedGray
            )

            if (active != null && active.history.size >= 2) {
                Spacer(modifier = Modifier.height(10.dp))
                RssiHistoryGraph(
                    history = active.history,
                    color = zoneColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (radarState.isScanning) {
                            onStopRadar()
                        } else if (!permissions.allBluetoothGranted || !permissions.locationGranted) {
                            val req = buildList {
                                addAll(PermissionManager.requiredBluetoothPermissions())
                                addAll(PermissionManager.requiredLocationPermissions())
                            }.distinct().toTypedArray()
                            permLauncher.launch(req)
                        } else {
                            onStartRadar()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("radar_toggle_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PureWhite,
                        contentColor = OledBlack
                    )
                ) {
                    Icon(
                        imageVector = if (radarState.isScanning) Icons.Rounded.Stop else Icons.Rounded.Radar,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (radarState.isScanning) "Stop Scan" else "Start Scan")
                }

                OutlinedButton(
                    onClick = onOpenNearbyFinder,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = PureWhite,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Arrow Mode", color = PureWhite)
                }
            }
        }

        // PLAY SOUND (FIND LEFT / FIND RIGHT / FIND BOTH)
        BazzCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.VolumeUp, contentDescription = "Play Sound", tint = PureWhite)
                Column {
                    Text("Play Locate Sound", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    Text(
                        "Stereo Bluetooth chirp (Left / Right / Both)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedGray
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocateSoundButton(
                    label = stringResource(R.string.locate_find_left),
                    active = activeLocateAudio == LocateAudioTarget.LEFT,
                    tag = "find_left_button",
                    onClick = { onToggleLocateAudio(LocateAudioTarget.LEFT) },
                    modifier = Modifier.weight(1f)
                )
                LocateSoundButton(
                    label = stringResource(R.string.locate_find_right),
                    active = activeLocateAudio == LocateAudioTarget.RIGHT,
                    tag = "find_right_button",
                    onClick = { onToggleLocateAudio(LocateAudioTarget.RIGHT) },
                    modifier = Modifier.weight(1f)
                )
                LocateSoundButton(
                    label = stringResource(R.string.locate_find_both),
                    active = activeLocateAudio == LocateAudioTarget.BOTH,
                    tag = "find_both_button",
                    onClick = { onToggleLocateAudio(LocateAudioTarget.BOTH) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // LAST KNOWN GPS LOCATION CARD
        BazzCard(
            modifier = Modifier
                .clickable(onClick = onOpenLastKnownLocation)
                .testTag("open_last_known_location_card")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = "Last Known Location",
                    tint = AppleBlue,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.locate_last_known),
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite
                    )
                    Text(
                        text = if (matchingSaved?.lastLatitude != null) {
                            "${String.format("%.4f, %.4f", matchingSaved.lastLatitude, matchingSaved.lastLongitude)} · ${formatRelativeTimestamp(matchingSaved.lastLocationTimestamp)}"
                        } else {
                            "Tap to capture & navigate to saved phone GPS spot"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedGray
                    )
                }
                Surface(
                    onClick = {
                        if (!permissions.locationGranted) {
                            permLauncher.launch(PermissionManager.requiredLocationPermissions())
                        } else {
                            onCaptureLocationNow()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = DarkElevatedSurface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = "Save Spot", tint = PureWhite, modifier = Modifier.size(16.dp))
                        Text("Pin", style = MaterialTheme.typography.labelSmall, color = PureWhite)
                    }
                }
            }
        }

        // Observed live Bluetooth beacons
        if (radarState.nearbyBeacons.isNotEmpty()) {
            BazzCard {
                Text("Observed Bluetooth Signals", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Spacer(modifier = Modifier.height(6.dp))
                radarState.nearbyBeacons.forEach { beacon ->
                    val isTracked = active?.address.equals(beacon.address, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectBeacon(beacon.address) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = beacon.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isTracked) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isTracked) AppleGreen else PureWhite
                            )
                            Text(
                                "${beacon.zone.label} · ${beacon.sourceLabel} · ${formatRelativeTimestamp(beacon.lastSeenMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedGray
                            )
                        }
                        Text(
                            "${beacon.filteredRssi.toInt()} dBm",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isTracked) AppleGreen else AppleBlue
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun LocateComponentStatusTile(
    snapshot: ComponentTrackSnapshot,
    accentColor: Color,
    highlighted: Boolean,
    onClick: () -> Unit,
    onToggleFound: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isFound = snapshot.isFoundNearby || snapshot.manuallyMarkedFound
    val statusLine = when {
        isFound -> "Found ✓"
        snapshot.isDetected && snapshot.distanceMeters != null -> {
            val d = ProximityEngine.formatDistance(snapshot.distanceMeters)
            "${d.first} ${d.second}"
        }
        snapshot.isDetected -> "${snapshot.rssiDbm?.toInt()} dBm"
        snapshot.component == TrackedComponent.CHARGING_CASE -> "Open lid"
        else -> "Waiting"
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (highlighted) DarkElevatedSurface else DarkElevatedSurface.copy(alpha = 0.45f),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isFound -> AppleGreen.copy(alpha = 0.7f)
                highlighted && snapshot.isDetected -> accentColor.copy(alpha = 0.6f)
                else -> DarkHairline
            }
        ),
        modifier = modifier.testTag("locate_tile_${snapshot.component.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            if (isFound) AppleGreen else if (snapshot.isDetected) accentColor else MutedGray.copy(alpha = 0.5f),
                            CircleShape
                        )
                )
                Text(
                    text = snapshot.component.displayName,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (highlighted) PureWhite else MutedGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = statusLine,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = when {
                    isFound -> AppleGreen
                    snapshot.isDetected -> accentColor
                    else -> MutedGray
                },
                maxLines = 1,
                softWrap = false
            )
            if (snapshot.isDetected || isFound) {
                Text(
                    text = if (isFound) "Track again" else "Mark found",
                    style = MaterialTheme.typography.labelSmall,
                    color = PureWhite.copy(alpha = 0.62f),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clickable(onClick = onToggleFound)
                )
            }
        }
    }
}

@Composable
private fun LocateSoundButton(
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.testTag(tag),
        shape = RoundedCornerShape(14.dp),
        color = if (active) AppleRed else DarkElevatedSurface,
        border = BorderStroke(1.dp, if (active) PureWhite else DarkHairline)
    ) {
        Text(
            text = if (active) "Stop" else label,
            style = MaterialTheme.typography.labelMedium,
            color = PureWhite,
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp)
        )
    }
}

@Composable
private fun BleRadarCanvas(
    isScanning: Boolean,
    normalizedStrength: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "radarSweep")
    val sweepDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepDeg"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radarPulse"
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val maxR = minOf(size.width, size.height) * 0.45f

        listOf(0.32f, 0.58f, 0.82f, 1.0f).forEach { factor ->
            drawCircle(
                color = PureWhite.copy(alpha = 0.12f),
                radius = maxR * factor,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        if (isScanning) {
            drawCircle(
                color = accentColor.copy(alpha = (1f - pulse) * 0.45f),
                radius = maxR * pulse,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
            val rad = Math.toRadians(sweepDeg.toDouble())
            val end = Offset(
                center.x + (maxR * cos(rad)).toFloat(),
                center.y + (maxR * sin(rad)).toFloat()
            )
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(accentColor.copy(alpha = 0.08f), accentColor.copy(alpha = 0.85f)),
                    start = center,
                    end = end
                ),
                start = center,
                end = end,
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        if (normalizedStrength > 0.02f) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent),
                    center = center,
                    radius = maxR * (0.28f + normalizedStrength * 0.65f)
                ),
                radius = maxR * (0.28f + normalizedStrength * 0.65f),
                center = center
            )
        }
    }
}

@Composable
private fun RssiHistoryGraph(
    history: List<Float>,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (history.size < 2) return@Canvas
        val step = size.width / (history.size - 1)
        val path = Path()
        history.forEachIndexed { idx, rssi ->
            val norm = ((rssi + 100f) / 62f).coerceIn(0f, 1f)
            val x = idx * step
            val y = size.height * (1f - norm * 0.86f) - 4f
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}
