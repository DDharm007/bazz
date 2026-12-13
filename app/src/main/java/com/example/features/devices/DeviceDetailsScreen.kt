package com.example.features.devices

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.deviceengine.ActiveDeviceSession
import com.example.ui.components.BazzCard
import com.example.ui.components.HonestyNoticeCard
import com.example.ui.theme.LightBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SubtleBorderBlue
import com.example.ui.theme.SuccessGreen

@Composable
fun DeviceDetailsScreen(
    session: ActiveDeviceSession,
    onBack: () -> Unit
) {
    val caps = session.capabilities
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("device_details_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("device_details_back")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = "Device Details",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        BazzCard {
            Text(session.deviceName, style = MaterialTheme.typography.headlineSmall, color = PureWhite)
            Spacer(modifier = Modifier.height(4.dp))
            Text(caps.driverSpec, style = MaterialTheme.typography.bodyMedium, color = MutedBlue)
            Spacer(modifier = Modifier.height(14.dp))
            DetailRow("Manufacturer", session.manufacturer)
            DetailRow("Connection", session.connectionStatus.label)
            DetailRow("Bluetooth Address", session.address ?: "Not connected")
            DetailRow("Firmware Revision", session.firmwareVersion ?: "Unavailable (GATT 0x2A26)")
            DetailRow("3D Model Asset", session.model.modelAsset.assetPath)
            DetailRow("Case Dimensions", session.model.modelAsset.dimensionsMm)
            DetailRow("USB-C Cable Telemetry", session.battery.usbCableConnected?.toString() ?: "Not exposed by hardware")
        }

        BazzCard {
            Text(
                text = "Verified Hardware Capabilities",
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite
            )
            Spacer(modifier = Modifier.height(10.dp))
            CapabilityRow("Active Noise Cancellation (ANC)", caps.supportsAnc)
            CapabilityRow("Transparency Mode", caps.supportsTransparency)
            CapabilityRow("Adaptive ANC & Intensity", caps.supportsAdaptiveAnc)
            CapabilityRow("Android AudioFX 10-Band EQ", caps.supportsAndroidAppEq)
            CapabilityRow("Hardware Earbud DSP EQ", caps.supportsHardwareDspEq)
            CapabilityRow("BLE Fast Pair Battery Parsing", caps.supportsCaseBatteryViaBleAdv)
            CapabilityRow("Touch Gesture Configuration", caps.supportsTouchCustomization)
            CapabilityRow("Vendor Individual Earbud Chime", caps.supportsIndividualEarbudRing)
            CapabilityRow("Vendor GATT Control Channel", session.gattVendorChannelAvailable)
        }

        HonestyNoticeCard(
            title = "Protocol & Telemetry Report",
            body = caps.protocolNotes
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MutedBlue)
        Text(value, style = MaterialTheme.typography.bodySmall, color = PureWhite)
    }
    HorizontalDivider(color = SubtleBorderBlue.copy(alpha = 0.3f))
}

@Composable
private fun CapabilityRow(label: String, supported: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = PureWhite, modifier = Modifier.weight(1f))
        Icon(
            imageVector = if (supported) Icons.Rounded.CheckCircle else Icons.Rounded.RemoveCircleOutline,
            contentDescription = if (supported) "Supported" else "Unavailable",
            tint = if (supported) SuccessGreen else LightBlue.copy(alpha = 0.55f)
        )
    }
}
