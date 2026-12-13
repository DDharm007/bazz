package com.example.features.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.permissions.PermissionManager
import com.example.core.permissions.PermissionSnapshot
import com.example.ui.components.BazzCard
import com.example.ui.components.BazzLogoMark
import com.example.ui.theme.DeepOcean
import com.example.ui.theme.LightBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SecondaryBlue
import com.example.ui.theme.SecondaryWhite
import com.example.ui.theme.SuccessGreen
import com.example.visualization.DeviceRenderer
import com.example.visualization.DeviceVisualState
import com.example.visualization.EarbudModelAsset
import com.example.visualization.TelemetrySource
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    permissions: PermissionSnapshot,
    onPermissionsChanged: () -> Unit,
    onFinish: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    var showPermissionsStep by remember { mutableStateOf(false) }

    val btLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onPermissionsChanged() }

    val locLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onPermissionsChanged() }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onPermissionsChanged() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(OceanBlue, DeepOcean)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("onboarding_screen")
    ) {
        if (showPermissionsStep) {
            ProgressivePermissionsStep(
                permissions = permissions,
                onRequestBluetooth = { btLauncher.launch(PermissionManager.requiredBluetoothPermissions()) },
                onRequestLocation = { locLauncher.launch(PermissionManager.requiredLocationPermissions()) },
                onRequestNotifications = {
                    val perms = PermissionManager.requiredNotificationPermissions()
                    if (perms.isNotEmpty()) notifLauncher.launch(perms) else onPermissionsChanged()
                },
                onContinue = onFinish
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BazzLogoMark(size = 28.dp, tint = PureWhite)
                        Text(
                            text = stringResource(R.string.brand_wordmark),
                            style = MaterialTheme.typography.titleMedium,
                            color = PureWhite
                        )
                    }
                    TextButton(
                        onClick = { showPermissionsStep = true },
                        modifier = Modifier.testTag("onboarding_skip_button")
                    ) {
                        Text(text = stringResource(R.string.action_skip), color = MutedBlue)
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { page ->
                    when (page) {
                        0 -> OnboardingPageOne()
                        1 -> OnboardingPageTwo()
                        else -> OnboardingPageThree()
                    }
                }

                // Page indicators
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    repeat(3) { idx ->
                        val active = pagerState.currentPage == idx
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(6.dp)
                                .width(if (active) 24.dp else 6.dp)
                                .background(
                                    color = if (active) PureWhite else LightBlue.copy(alpha = 0.45f),
                                    shape = CircleShape
                                )
                        )
                    }
                }

                Button(
                    onClick = {
                        if (pagerState.currentPage < 2) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        } else {
                            showPermissionsStep = true
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("onboarding_next_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PureWhite,
                        contentColor = OceanBlue
                    )
                ) {
                    Text(
                        text = if (pagerState.currentPage < 2) {
                            stringResource(R.string.action_continue)
                        } else {
                            stringResource(R.string.action_get_started)
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingPageOne() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = SecondaryBlue.copy(alpha = 0.65f),
            modifier = Modifier.size(132.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = "Universal Wireless Audio",
                    tint = PureWhite,
                    modifier = Modifier.size(62.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(36.dp))
        Text(
            text = stringResource(R.string.onboarding_title_1),
            style = MaterialTheme.typography.displayMedium,
            color = PureWhite,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.onboarding_body_1),
            style = MaterialTheme.typography.bodyLarge,
            color = SecondaryWhite,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SupportedDeviceChip("OnePlus Nord Buds 3R")
            SupportedDeviceChip("OPPO Enco Air5")
        }
    }
}

@Composable
private fun OnboardingPageTwo() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(290.dp)
        ) {
            DeviceRenderer(
                model = EarbudModelAsset.OPPO_ENCO_AIR5,
                visualState = DeviceVisualState.CASE_OPEN,
                telemetrySource = TelemetrySource.INTERACTIVE_PREVIEW,
                showControls = false,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.onboarding_title_2),
            style = MaterialTheme.typography.displayMedium,
            color = PureWhite,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.onboarding_body_2),
            style = MaterialTheme.typography.bodyLarge,
            color = SecondaryWhite,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun OnboardingPageThree() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = SecondaryBlue.copy(alpha = 0.65f),
            modifier = Modifier.size(132.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Radar,
                    contentDescription = "BLE Proximity Radar",
                    tint = PureWhite,
                    modifier = Modifier.size(62.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(36.dp))
        Text(
            text = stringResource(R.string.onboarding_title_3),
            style = MaterialTheme.typography.displayMedium,
            color = PureWhite,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.onboarding_body_3),
            style = MaterialTheme.typography.bodyLarge,
            color = SecondaryWhite,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SupportedDeviceChip(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = SecondaryBlue.copy(alpha = 0.72f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = PureWhite,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ProgressivePermissionsStep(
    permissions: PermissionSnapshot,
    onRequestBluetooth: () -> Unit,
    onRequestLocation: () -> Unit,
    onRequestNotifications: () -> Unit,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Permissions, Your Way.",
            style = MaterialTheme.typography.headlineLarge,
            color = PureWhite
        )
        Text(
            text = "BAZZ operates 100% locally on your device. Grant only the permissions you need — you can adjust them anytime in Settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = SecondaryWhite
        )

        Spacer(modifier = Modifier.height(6.dp))

        PermissionGrantCard(
            icon = Icons.Rounded.Bluetooth,
            title = stringResource(R.string.permission_bt_title),
            description = stringResource(R.string.permission_bt_desc),
            granted = permissions.allBluetoothGranted,
            buttonTag = "grant_bluetooth_button",
            onGrant = onRequestBluetooth
        )

        PermissionGrantCard(
            icon = Icons.Rounded.LocationOn,
            title = stringResource(R.string.permission_location_title),
            description = stringResource(R.string.permission_location_desc),
            granted = permissions.locationGranted,
            buttonTag = "grant_location_button",
            onGrant = onRequestLocation
        )

        PermissionGrantCard(
            icon = Icons.Rounded.NotificationsActive,
            title = stringResource(R.string.permission_notif_title),
            description = stringResource(R.string.permission_notif_desc),
            granted = permissions.notificationsGranted,
            buttonTag = "grant_notifications_button",
            onGrant = onRequestNotifications
        )

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("enter_bazz_button"),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PureWhite,
                contentColor = OceanBlue
            )
        ) {
            Text(
                text = "Enter BAZZ",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun PermissionGrantCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    buttonTag: String,
    onGrant: () -> Unit
) {
    BazzCard {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = SecondaryBlue,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = PureWhite,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite
                    )
                    if (granted) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Granted",
                            tint = SuccessGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedBlue
                )
                if (!granted) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onGrant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag(buttonTag)
                    ) {
                        Text(text = "Allow", color = PureWhite)
                    }
                }
            }
        }
    }
}
