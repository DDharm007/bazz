package com.example.features.locator

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.database.SavedDeviceEntity
import com.example.core.permissions.PermissionManager
import com.example.core.permissions.PermissionSnapshot
import com.example.deviceengine.ActiveDeviceSession
import com.example.locator.LastKnownLocationProvider
import com.example.locator.PhoneLocationPoint
import com.example.locator.ProximityEngine
import com.example.ui.components.BazzCard
import com.example.ui.components.HonestyNoticeCard
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.AppleGreen
import com.example.ui.theme.AppleOrange
import com.example.ui.theme.DarkCardSurface
import com.example.ui.theme.MutedGray
import com.example.ui.theme.OledBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.DarkHairline

@Composable
fun LocationHistoryScreen(
    session: ActiveDeviceSession,
    savedDevices: List<SavedDeviceEntity>,
    livePhoneLocation: PhoneLocationPoint?,
    locationServiceEnabled: Boolean,
    permissions: PermissionSnapshot,
    onRefreshPermissions: () -> Unit,
    onStartLiveLocation: () -> Unit,
    onStopLiveLocation: () -> Unit,
    onCaptureNow: () -> Unit,
    onOpenPrecisionArrow: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val locPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
        onStartLiveLocation()
        onCaptureNow()
    }

    val matchingDevice = savedDevices.firstOrNull {
        (session.address != null && it.address.equals(session.address, ignoreCase = true)) ||
            it.name.equals(session.deviceName, ignoreCase = true)
    } ?: savedDevices.firstOrNull { it.lastLatitude != null }

    val hasCoords = matchingDevice?.lastLatitude != null && matchingDevice.lastLongitude != null

    // Automatically start live GPS fix and record initial spot if missing
    LaunchedEffect(permissions.locationGranted) {
        if (permissions.locationGranted) {
            onStartLiveLocation()
            if (!hasCoords) {
                onCaptureNow()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopLiveLocation() }
    }

    val gpsBearing = if (hasCoords && livePhoneLocation != null) {
        LastKnownLocationProvider.computeBearingToTarget(
            livePhoneLocation,
            matchingDevice!!.lastLatitude!!,
            matchingDevice.lastLongitude!!
        )
    } else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("location_history_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("location_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = stringResource(R.string.locate_last_known),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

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
                        text = "Device GPS is off. Tap here to enable Location Services.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PureWhite
                    )
                }
            }
        }

        // Interactive Dark Map Pin Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = DarkCardSurface,
            border = BorderStroke(1.dp, DarkHairline)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                DarkMapPinCanvas(
                    hasPin = hasCoords,
                    modifier = Modifier.fillMaxSize()
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, OledBlack.copy(alpha = 0.92f))
                            )
                        )
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = matchingDevice?.name ?: session.deviceName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = PureWhite
                        )
                        if (gpsBearing != null) {
                            val d = ProximityEngine.formatDistance(gpsBearing.distanceMeters)
                            Text(
                                text = "${d.first} ${d.second} away",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = AppleGreen
                            )
                        }
                    }
                    Text(
                        text = if (hasCoords) {
                            "${String.format("%.5f, %.5f", matchingDevice!!.lastLatitude, matchingDevice.lastLongitude)} · ±${matchingDevice.lastLocationAccuracyMeters?.toInt() ?: 0}m · ${formatRelativeTimestamp(matchingDevice.lastLocationTimestamp)}"
                        } else if (livePhoneLocation != null) {
                            "Phone GPS ready (±${livePhoneLocation.accuracyMeters.toInt()}m) — tap Update Spot to pin"
                        } else {
                            "Waiting for phone GPS fix…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AppleBlue
                    )
                }
            }
        }

        // Guide with Apple Precision Arrow directly toward saved GPS spot
        if (hasCoords) {
            Button(
                onClick = onOpenPrecisionArrow,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("guide_with_arrow_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppleGreen,
                    contentColor = PureWhite
                )
            ) {
                Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text("Guide with Precision Arrow", fontWeight = FontWeight.SemiBold)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    if (!permissions.locationGranted) {
                        locPermLauncher.launch(PermissionManager.requiredLocationPermissions())
                    } else {
                        onCaptureNow()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("capture_location_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PureWhite,
                    contentColor = OledBlack
                )
            ) {
                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (permissions.locationGranted) "Update Spot" else "Allow GPS")
            }

            OutlinedButton(
                onClick = {
                    if (hasCoords) {
                        val lat = matchingDevice!!.lastLatitude!!
                        val lng = matchingDevice.lastLongitude!!
                        val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(matchingDevice.name)})")
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    }
                },
                enabled = hasCoords,
                modifier = Modifier
                    .weight(1f)
                    .testTag("navigate_maps_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.Navigation, contentDescription = null, tint = PureWhite, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Maps", color = PureWhite)
            }
        }

        HonestyNoticeCard(
            title = "Phone-Recorded Location",
            body = stringResource(R.string.locate_disclaimer)
        )

        val devicesWithLoc = savedDevices.filter { it.lastLatitude != null && it.lastLongitude != null }
        if (devicesWithLoc.isNotEmpty()) {
            BazzCard {
                Text("Recorded Device Locations", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Spacer(modifier = Modifier.height(10.dp))
                devicesWithLoc.forEach { dev ->
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Text(dev.name, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                        Text(
                            "${String.format("%.5f, %.5f", dev.lastLatitude, dev.lastLongitude)} · Accuracy ±${dev.lastLocationAccuracyMeters?.toInt() ?: 0}m · ${formatRelativeTimestamp(dev.lastLocationTimestamp)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedGray
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun DarkMapPinCanvas(
    hasPin: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val step = 36.dp.toPx()
        var x = 0f
        while (x < size.width) {
            drawLine(
                color = PureWhite.copy(alpha = 0.06f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1.dp.toPx()
            )
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(
                color = PureWhite.copy(alpha = 0.06f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx()
            )
            y += step
        }

        val center = Offset(size.width * 0.5f, size.height * 0.42f)
        if (hasPin) {
            drawCircle(
                color = AppleGreen.copy(alpha = 0.18f),
                radius = 56.dp.toPx(),
                center = center
            )
            drawCircle(
                color = AppleGreen.copy(alpha = 0.72f),
                radius = 56.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = PureWhite,
                radius = 10.dp.toPx(),
                center = center
            )
            drawCircle(
                color = AppleGreen,
                radius = 6.dp.toPx(),
                center = center
            )
        } else {
            drawCircle(
                color = PureWhite.copy(alpha = 0.22f),
                radius = 36.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}
