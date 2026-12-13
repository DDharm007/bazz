package com.example.features.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.database.SavedDeviceEntity
import com.example.deviceengine.ActiveDeviceSession
import com.example.ui.components.BazzCard
import com.example.ui.components.StatusPill
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.LightBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SuccessGreen

@Composable
fun DeviceManagementScreen(
    session: ActiveDeviceSession,
    savedDevices: List<SavedDeviceEntity>,
    onOpenDiscovery: () -> Unit,
    onConnectDevice: (String, String) -> Unit,
    onForgetDevice: (String) -> Unit,
    onBack: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("device_management_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("device_mgmt_back")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = "Manage Devices",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = onOpenDiscovery, modifier = Modifier.testTag("add_device_button")) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add Device",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        item {
            BazzCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Active Workspace Device", style = MaterialTheme.typography.labelSmall, color = MutedBlue)
                        Text(session.deviceName, style = MaterialTheme.typography.titleLarge, color = PureWhite)
                        Text(session.manufacturer, style = MaterialTheme.typography.bodySmall, color = MutedBlue)
                    }
                    StatusPill(
                        label = session.connectionStatus.label,
                        dotColor = if (session.address != null) SuccessGreen else LightBlue
                    )
                }
            }
        }

        if (savedDevices.isEmpty()) {
            item {
                BazzCard {
                    Text("No saved Bluetooth history yet", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Connect OnePlus Nord Buds 3R, OPPO Enco Air5, or any wireless earbuds via Discovery to save them locally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedBlue
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onOpenDiscovery,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = OceanBlue)
                    ) {
                        Text("Discover Devices")
                    }
                }
            }
        } else {
            item {
                Text(
                    text = "Saved Locally",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            items(savedDevices, key = { it.address }) { dev ->
                BazzCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dev.name, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                            Text(
                                "${dev.manufacturer} · ${dev.address}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedBlue
                            )
                            Text(
                                "Last connected ${formatRelativeTimestamp(dev.lastConnectedAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LightBlue
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { onConnectDevice(dev.address, dev.name) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = OceanBlue)
                            ) {
                                Text("Connect")
                            }
                            IconButton(onClick = { onForgetDevice(dev.address) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Forget ${dev.name}",
                                    tint = MutedBlue
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}
