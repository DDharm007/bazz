package com.example.features.devices

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.database.SavedDeviceEntity
import com.example.core.permissions.PermissionManager
import com.example.core.permissions.PermissionSnapshot
import com.example.deviceengine.DiscoveredDevice
import com.example.deviceengine.DiscoveryUiState
import com.example.deviceengine.SupportedDeviceModel
import com.example.ui.components.BazzCard
import com.example.ui.components.StatusPill
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.LightBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SecondaryBlue
import com.example.ui.theme.SubtleBorderBlue
import com.example.ui.theme.SuccessGreen

@Composable
fun DeviceDiscoveryScreen(
    discoveryState: DiscoveryUiState,
    savedDevices: List<SavedDeviceEntity>,
    permissions: PermissionSnapshot,
    onRefreshPermissions: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onPairDevice: (String, String) -> Unit,
    onConnectDevice: (String, String) -> Unit,
    onSelectSupportedPreview: (SupportedDeviceModel) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val btPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
        onStartScan()
    }

    LaunchedEffect(Unit) {
        onRefreshPermissions()
    }

    DisposableEffect(Unit) {
        onDispose { onStopScan() }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .testTag("device_discovery_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("discovery_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = "Connect Device",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(
                    onClick = {
                        if (discoveryState.isScanning) onStopScan()
                        else if (!permissions.allBluetoothGranted) {
                            btPermLauncher.launch(PermissionManager.requiredBluetoothPermissions())
                        } else {
                            onStartScan()
                        }
                    },
                    modifier = Modifier.testTag("discovery_scan_button")
                ) {
                    if (discoveryState.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = PureWhite,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Scan for Devices",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }

        // Scan status & controls
        item {
            BazzCard {
                Text(
                    text = discoveryState.statusNote,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PureWhite
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            if (!permissions.allBluetoothGranted) {
                                btPermLauncher.launch(PermissionManager.requiredBluetoothPermissions())
                            } else if (discoveryState.isScanning) {
                                onStopScan()
                            } else {
                                onStartScan()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PureWhite,
                            contentColor = OceanBlue
                        ),
                        modifier = Modifier.testTag("discovery_primary_scan_btn")
                    ) {
                        Text(
                            text = when {
                                !permissions.allBluetoothGranted -> "Allow Bluetooth"
                                discoveryState.isScanning -> "Stop Scan"
                                else -> "Scan Nearby"
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("open_bt_settings_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SettingsBluetooth,
                            contentDescription = null,
                            tint = PureWhite,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Android BT", color = PureWhite)
                    }
                }
            }
        }

        // Supported BAZZ flagship devices
        item {
            Text(
                text = "Supported BAZZ Integrations",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        items(
            listOf(
                SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R,
                SupportedDeviceModel.OPPO_ENCO_AIR5
            )
        ) { model ->
            BazzCard(
                modifier = Modifier
                    .clickable {
                        onSelectSupportedPreview(model)
                        onBack()
                    }
                    .testTag("supported_device_${model.id}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = SecondaryBlue,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = model.displayName,
                                tint = PureWhite
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = model.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = PureWhite
                        )
                        Text(
                            text = "${model.manufacturer} · Dedicated 3D model & protocol adapter",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedBlue
                        )
                    }
                    StatusPill(label = "3D Ready", dotColor = LightBlue)
                }
            }
        }

        // Paired Android Bluetooth devices
        if (discoveryState.pairedDevices.isNotEmpty()) {
            item {
                Text(
                    text = "Paired Bluetooth Devices",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            items(discoveryState.pairedDevices, key = { "paired_${it.address}" }) { dev ->
                BluetoothDeviceRow(
                    device = dev,
                    onClick = {
                        onConnectDevice(dev.address, dev.name)
                        onBack()
                    }
                )
            }
        }

        // Nearby BLE advertisements
        if (discoveryState.nearbyDevices.isNotEmpty()) {
            item {
                Text(
                    text = "Nearby Discovered Devices",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            items(discoveryState.nearbyDevices, key = { "nearby_${it.address}" }) { dev ->
                BluetoothDeviceRow(
                    device = dev,
                    onClick = {
                        if (dev.isPaired) {
                            onConnectDevice(dev.address, dev.name)
                            onBack()
                        } else {
                            onPairDevice(dev.address, dev.name)
                        }
                    }
                )
            }
        }

        // Previously connected devices from Room
        if (savedDevices.isNotEmpty()) {
            item {
                Text(
                    text = "Previously Connected",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            items(savedDevices, key = { "saved_${it.address}" }) { saved ->
                BazzCard(
                    modifier = Modifier.clickable {
                        onConnectDevice(saved.address, saved.name)
                        onBack()
                    }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(saved.name, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                            Text(
                                "${saved.manufacturer} · Last seen ${formatRelativeTimestamp(saved.lastConnectedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedBlue
                            )
                        }
                        Text(
                            saved.address.takeLast(8),
                            style = MaterialTheme.typography.labelSmall,
                            color = LightBlue
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun BluetoothDeviceRow(
    device: DiscoveredDevice,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (device.isConnected) SuccessGreen.copy(alpha = 0.6f) else SubtleBorderBlue.copy(alpha = 0.45f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (device.isConnected) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                contentDescription = device.name,
                tint = if (device.isConnected) SuccessGreen else PureWhite
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Text(
                    text = buildString {
                        append(device.manufacturer)
                        if (device.rssi != null) append(" · ${device.rssi} dBm")
                        if (device.isPaired) append(" · Paired") else append(" · Tap to pair")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedBlue
                )
            }
            StatusPill(
                label = if (device.isConnected) "Connected" else if (device.isPaired) "Connect" else "Pair",
                dotColor = if (device.isConnected) SuccessGreen else LightBlue
            )
        }
    }
}
