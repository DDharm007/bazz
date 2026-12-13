package com.example.features.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Earbuds
import androidx.compose.material.icons.rounded.HeadphonesBattery
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.deviceengine.ActiveDeviceSession
import com.example.deviceengine.SupportedDeviceModel
import com.example.ui.theme.AppleGreen
import com.example.ui.theme.DarkCardSurface
import com.example.ui.theme.MutedGray
import com.example.ui.theme.PureWhite

fun productDrawableFor(model: SupportedDeviceModel): Int = when (model) {
    SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R -> R.drawable.img_oneplus_nord_buds_3r
    SupportedDeviceModel.OPPO_ENCO_AIR5 -> R.drawable.img_oppo_enco_air5
    SupportedDeviceModel.GENERIC_WIRELESS -> R.drawable.img_oneplus_nord_buds_3r
}

/**
 * Floating iOS-style Quick Connect popup card (matching Panel 1 of the reference screenshot),
 * displaying the real official product image and honest L / R / Case battery percentages.
 */
@Composable
fun QuickConnectPopupCard(
    displayName: String,
    session: ActiveDeviceSession,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = DarkCardSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_connect_popup")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = PureWhite,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(32.dp)
                                .testTag("close_quick_connect_popup")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = MutedGray
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Image(
                        painter = painterResource(id = productDrawableFor(session.model)),
                        contentDescription = displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(168.dp)
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    val leftPct = session.battery.left.percentage ?: session.battery.combinedHfpPercent
                    val rightPct = session.battery.right.percentage ?: session.battery.combinedHfpPercent
                    val casePct = session.battery.caseBattery.percentage

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PopupBatteryItem(
                            icon = Icons.Rounded.Earbuds,
                            label = "L",
                            percent = leftPct,
                            charging = session.battery.left.isCharging == true
                        )
                        PopupBatteryItem(
                            icon = Icons.Rounded.Earbuds,
                            label = "R",
                            percent = rightPct,
                            charging = session.battery.right.isCharging == true
                        )
                        PopupBatteryItem(
                            icon = Icons.Rounded.HeadphonesBattery,
                            label = "Case",
                            percent = casePct,
                            charging = session.battery.caseBattery.isCharging == true
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = session.battery.sourceNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedGray
                    )
                }
            }
        }
    }
}

@Composable
private fun PopupBatteryItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    percent: Int?,
    charging: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = if (charging) Icons.Rounded.BatteryChargingFull else icon,
            contentDescription = label,
            tint = if (charging) AppleGreen else PureWhite,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = "$label ${percent?.let { "$it%" } ?: "—"}",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = PureWhite
        )
    }
}
