package com.example.features.locator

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LocationOn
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.LocateAudioTarget
import com.example.core.permissions.PermissionManager
import com.example.core.permissions.PermissionSnapshot
import com.example.deviceengine.ActiveDeviceSession
import com.example.locator.BleRadarState
import com.example.locator.ProximityEngine
import com.example.locator.ProximityZone
import com.example.ui.components.BazzCard
import com.example.ui.components.BazzSectionHeader
import com.example.ui.components.HonestyNoticeCard
import com.example.ui.components.StatusPill
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.DeepOcean
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.IceBlue
import com.example.ui.theme.LightBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SecondaryBlue
import com.example.ui.theme.SubtleBorderBlue
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningOrange
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun LocateScreen(
    session: ActiveDeviceSession,
    radarState: BleRadarState,
    activeLocateAudio: LocateAudioTarget,
    permissions: PermissionSnapshot,
    onRefreshPermissions: () -> Unit,
    onStartRadar: () -> Unit,
    onStopRadar: () -> Unit,
    onSelectBeacon: (String) -> Unit,
    onOpenNearbyFinder: () -> Unit,
    onOpenLastKnownLocation: () -> Unit,
    onToggleLocateAudio: (LocateAudioTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
        onStartRadar()
    }

    DisposableEffect(Unit) {
        onDispose { onStopRadar() }
    }

    val active = radarState.activeReading
    val zone = active?.zone ?: ProximityZone.SIGNAL_LOST
    val zoneColor = when (zone) {
        ProximityZone.VERY_CLOSE -> SuccessGreen
        ProximityZone.NEARBY -> IceBlue
        ProximityZone.GETTING_FARTHER -> WarningOrange
        ProximityZone.WEAK_SIGNAL -> WarningOrange
        ProximityZone.SIGNAL_LOST -> MutedBlue
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag("locate_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BazzSectionHeader(
            title = "Find My Earbuds",
            subtitle = session.deviceName,
            trailing = {
                StatusPill(
                    label = if (radarState.isScanning) "Scanning" else "Standby",
                    dotColor = if (radarState.isScanning) SuccessGreen else LightBlue
                )
            }
        )

        // RADAR VISUALIZATION CARD
        BazzCard(containerColor = DeepOcean) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(214.dp),
                contentAlignment = Alignment.Center
            ) {
                BleRadarCanvas(
                    isScanning = radarState.isScanning,
                    normalizedStrength = ProximityEngine.normalizedSignalMeter(active?.filteredRssi),
                    accentColor = zoneColor,
                    modifier = Modifier.fillMaxSize()
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = zone.label,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                    Text(
                        text = active?.let { "${it.filteredRssi.toInt()} dBm · ${it.stabilityPercent}% stable" }
                            ?: "No live BLE packet",
                        style = MaterialTheme.typography.bodySmall,
                        color = IceBlue
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (active != null) zone.guidance else radarState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MutedBlue
            )

            // Live Filtered RSSI Signal Graph
            if (active != null && active.history.size >= 2) {
                Spacer(modifier = Modifier.height(12.dp))
                RssiHistoryGraph(
                    history = active.history,
                    color = zoneColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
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
                        } else if (!permissions.allBluetoothGranted) {
                            permLauncher.launch(PermissionManager.requiredBluetoothPermissions())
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
                        contentColor = OceanBlue
                    )
                ) {
                    Icon(
                        imageVector = if (radarState.isScanning) Icons.Rounded.Stop else Icons.Rounded.Radar,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (radarState.isScanning) "Stop Radar" else "Start Radar")
                }

                OutlinedButton(
                    onClick = onOpenNearbyFinder,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_nearby_finder_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = PureWhite,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Nearby Mode", color = PureWhite)
                }
            }
        }

        // PLAY SOUND (FIND LEFT / FIND RIGHT / FIND BOTH)
        BazzCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.VolumeUp, contentDescription = "Play Sound", tint = PureWhite)
                Column {
                    Text("Play Locate Sound", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    Text(
                        "Bluetooth A2DP stereo channel beacon (Left / Right / Both)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedBlue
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
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Plays an audible chirp over active Bluetooth A2DP audio panned strictly to the selected earbud channel. Remove earbuds from your ears before playing.",
                style = MaterialTheme.typography.bodySmall,
                color = MutedBlue
            )
        }

        // LAST KNOWN LOCATION SHORTCUT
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
                    tint = IceBlue,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.locate_last_known),
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite
                    )
                    Text(
                        text = "View map marker, timestamp & phone GPS accuracy",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedBlue
                    )
                }
            }
        }

        // Nearby observed BLE beacons (if any live advertisements received)
        if (radarState.nearbyBeacons.isNotEmpty()) {
            BazzCard {
                Text("Observed BLE Advertisements", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Spacer(modifier = Modifier.height(8.dp))
                radarState.nearbyBeacons.forEach { beacon ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectBeacon(beacon.address) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(beacon.name, style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                            Text(
                                "${beacon.zone.label} · ${formatRelativeTimestamp(beacon.lastSeenMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedBlue
                            )
                        }
                        Text(
                            "${beacon.filteredRssi.toInt()} dBm",
                            style = MaterialTheme.typography.labelMedium,
                            color = IceBlue
                        )
                    }
                }
            }
        }

        HonestyNoticeCard(
            title = "Signal Proximity Accuracy",
            body = "BLE RSSI fluctuates with walls, pockets, and orientation. BAZZ reports filtered proximity zones instead of fabricated meter distances and does not claim Ultra-Wideband (UWB) precision."
        )

        Spacer(modifier = Modifier.height(16.dp))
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
        color = if (active) ErrorRed else SecondaryBlue.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, if (active) PureWhite else SubtleBorderBlue.copy(alpha = 0.55f))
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
                color = SubtleBorderBlue.copy(alpha = 0.42f),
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
                    colors = listOf(accentColor.copy(alpha = 0.1f), accentColor.copy(alpha = 0.85f)),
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
