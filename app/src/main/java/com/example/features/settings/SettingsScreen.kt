package com.example.features.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.database.UserSettings
import com.example.core.permissions.PermissionSnapshot
import com.example.deviceengine.ActiveDeviceSession
import com.example.ui.components.BazzCard
import com.example.ui.components.BazzSectionHeader
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SubtleBorderBlue
import com.example.ui.theme.SuccessGreen
import com.example.visualization.RenderEngineMode

@Composable
fun SettingsScreen(
    session: ActiveDeviceSession,
    settings: UserSettings,
    permissions: PermissionSnapshot,
    onToggleLightMode: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleLeftBehind: (Boolean) -> Unit,
    onToggleBackgroundMonitor: (Boolean) -> Unit,
    onToggleHighQualityAnim: (Boolean) -> Unit,
    onSelectRenderMode: (RenderEngineMode) -> Unit,
    onOpenDeviceManagement: () -> Unit,
    onOpenDeviceDetails: () -> Unit,
    onOpenLocationHistory: () -> Unit,
    onOpenActivityHistory: () -> Unit,
    onClearHistory: () -> Unit,
    onClearAllData: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var infoDialogTitle by remember { mutableStateOf<String?>(null) }
    var infoDialogBody by remember { mutableStateOf("") }
    var confirmClearAll by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BazzSectionHeader(
            title = "Settings",
            subtitle = "BAZZ · Your Audio. Your Control."
        )

        // GENERAL
        SettingsGroupTitle("GENERAL")
        BazzCard(contentPadding = 16.dp) {
            SettingsToggleRow(
                title = "Light Appearance",
                subtitle = "Switch between Ocean Blue and Coastal Light surfaces",
                checked = settings.useLightMode,
                tag = "toggle_light_mode",
                onCheckedChange = onToggleLightMode
            )
            SettingsDivider()
            SettingsToggleRow(
                title = "Notifications",
                subtitle = "Low battery and disconnect alerts",
                checked = settings.notificationsEnabled,
                tag = "toggle_notifications",
                onCheckedChange = onToggleNotifications
            )
            SettingsDivider()
            SettingsToggleRow(
                title = "Haptic Feedback",
                subtitle = "Subtle tactile confirmation on audio controls",
                checked = settings.hapticsEnabled,
                tag = "toggle_haptics",
                onCheckedChange = onToggleHaptics
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Language",
                value = settings.languageLabel,
                onClick = {
                    infoDialogTitle = "Language"
                    infoDialogBody = "BAZZ follows your Android system language settings."
                }
            )
        }

        // DEVICE
        SettingsGroupTitle("DEVICE")
        BazzCard(contentPadding = 16.dp) {
            SettingsNavRow(
                title = "Device Management",
                value = session.deviceName,
                tag = "settings_device_management",
                onClick = onOpenDeviceManagement
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Device Information & Capabilities",
                value = session.firmwareVersion ?: "Inspect",
                tag = "settings_device_details",
                onClick = onOpenDeviceDetails
            )
        }

        // FINDING
        SettingsGroupTitle("FINDING")
        BazzCard(contentPadding = 16.dp) {
            SettingsToggleRow(
                title = "Left-Behind Alerts",
                subtitle = "Notify when earbuds unexpectedly disconnect",
                checked = settings.leftBehindAlertsEnabled,
                tag = "toggle_left_behind",
                onCheckedChange = onToggleLeftBehind
            )
            SettingsDivider()
            SettingsToggleRow(
                title = "Background Monitoring",
                subtitle = "Runs an Android connected-device foreground service to record disconnect spots",
                checked = settings.backgroundMonitoringEnabled,
                tag = "toggle_background_monitor",
                onCheckedChange = onToggleBackgroundMonitor
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Last-Known Location",
                value = "Map",
                tag = "settings_location_history",
                onClick = onOpenLocationHistory
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Activity History",
                value = "Timeline",
                tag = "settings_activity_history",
                onClick = onOpenActivityHistory
            )
        }

        // DISPLAY & 3D
        SettingsGroupTitle("DISPLAY")
        BazzCard(contentPadding = 16.dp) {
            SettingsToggleRow(
                title = "Smooth 3D Animations",
                subtitle = "Spring physics for lid hinge & earbud movement",
                checked = settings.highQualityAnimations,
                tag = "toggle_high_anim",
                onCheckedChange = onToggleHighQualityAnim
            )
            SettingsDivider()
            SettingsNavRow(
                title = "3D Rendering Engine",
                value = settings.renderEngineMode.label,
                tag = "settings_render_mode",
                onClick = {
                    val next = if (settings.renderEngineMode == RenderEngineMode.STUDIO_3D) {
                        RenderEngineMode.FILAMENT_GLB
                    } else {
                        RenderEngineMode.STUDIO_3D
                    }
                    onSelectRenderMode(next)
                }
            )
        }

        // PRIVACY
        SettingsGroupTitle("PRIVACY")
        BazzCard(contentPadding = 16.dp) {
            SettingsNavRow(
                title = "Bluetooth Permissions",
                value = if (permissions.allBluetoothGranted) "Granted" else "Needed",
                valueColor = if (permissions.allBluetoothGranted) SuccessGreen else IceBlue,
                onClick = { openAppSettings(context) }
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Location Permissions",
                value = if (permissions.locationGranted) "Granted" else "Optional",
                valueColor = if (permissions.locationGranted) SuccessGreen else IceBlue,
                onClick = { openAppSettings(context) }
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Clear Activity History",
                value = "Local Only",
                onClick = onClearHistory
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Clear All Local Data",
                value = "Reset",
                valueColor = ErrorRed,
                tag = "settings_clear_all_data",
                onClick = { confirmClearAll = true }
            )
        }

        // ABOUT
        SettingsGroupTitle("ABOUT")
        BazzCard(contentPadding = 16.dp) {
            SettingsNavRow(title = "BAZZ Version", value = "1.0.0 (Native)", onClick = {})
            SettingsDivider()
            SettingsNavRow(
                title = "Open-Source Licences",
                value = "View",
                onClick = {
                    infoDialogTitle = "Open-Source Licences"
                    infoDialogBody = "Built natively with Kotlin, Jetpack Compose, Material 3, AndroidX Room, DataStore, Navigation Compose, and Google Filament (Apache 2.0)."
                }
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Privacy Policy",
                value = "Local-First",
                onClick = {
                    infoDialogTitle = "BAZZ Privacy Guarantee"
                    infoDialogBody = "BAZZ requires no user account and no backend server. Bluetooth telemetry, custom EQ presets, touch mappings, activity logs, and phone GPS locations stay exclusively on your device unless you delete them."
                }
            )
            SettingsDivider()
            SettingsNavRow(
                title = "Support & Protocol Info",
                value = "Info",
                onClick = {
                    infoDialogTitle = "Hardware Compatibility"
                    infoDialogBody = "BAZZ integrates OnePlus Nord Buds 3R and OPPO Enco Air5 using standard Android Bluetooth, HFP, BLE Fast Pair, GATT, and AudioFX APIs, transparently indicating where manufacturer protocols restrict direct writes."
                }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    infoDialogTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { infoDialogTitle = null },
            title = { Text(title) },
            text = { Text(infoDialogBody) },
            confirmButton = {
                TextButton(onClick = { infoDialogTitle = null }) { Text("Done") }
            }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Clear All Local Data?") },
            text = { Text("Removes saved device records, last-known phone locations, and activity logs from this phone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllData()
                        confirmClearAll = false
                    }
                ) { Text("Delete Everything") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("Cancel") }
            }
        )
    }
}

private fun openAppSettings(context: android.content.Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        )
    }
}

@Composable
private fun SettingsGroupTitle(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp)
    )
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        color = SubtleBorderBlue.copy(alpha = 0.32f),
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MutedBlue)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OceanBlue,
                checkedTrackColor = PureWhite
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = IceBlue,
    tag: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = PureWhite, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, style = MaterialTheme.typography.bodySmall, color = valueColor)
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MutedBlue
            )
        }
    }
}
