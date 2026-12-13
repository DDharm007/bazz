package com.example.features.touch

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Earbuds
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.database.TouchConfigEntity
import com.example.deviceengine.ActiveDeviceSession
import com.example.deviceengine.TouchAction
import com.example.deviceengine.TouchGesture
import com.example.ui.components.BazzCard
import com.example.ui.components.HonestyNoticeCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.DeepOcean
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SecondaryBlue
import com.example.ui.theme.SubtleBorderBlue
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningOrange

@Composable
fun TouchStudioScreen(
    session: ActiveDeviceSession,
    savedConfig: TouchConfigEntity?,
    onUpdateGesture: (isLeft: Boolean, gesture: TouchGesture, action: TouchAction) -> Unit,
    onBack: () -> Unit
) {
    var selectedSideIsLeft by remember { mutableStateOf(true) }
    var editingGesture by remember { mutableStateOf<TouchGesture?>(null) }

    val caps = session.capabilities

    fun currentActionFor(isLeft: Boolean, gesture: TouchGesture): TouchAction {
        val raw = when {
            isLeft && gesture == TouchGesture.SINGLE_TAP -> savedConfig?.leftSingleTap
            isLeft && gesture == TouchGesture.DOUBLE_TAP -> savedConfig?.leftDoubleTap
            isLeft && gesture == TouchGesture.TRIPLE_TAP -> savedConfig?.leftTripleTap
            isLeft && gesture == TouchGesture.LONG_PRESS -> savedConfig?.leftLongPress
            !isLeft && gesture == TouchGesture.SINGLE_TAP -> savedConfig?.rightSingleTap
            !isLeft && gesture == TouchGesture.DOUBLE_TAP -> savedConfig?.rightDoubleTap
            !isLeft && gesture == TouchGesture.TRIPLE_TAP -> savedConfig?.rightTripleTap
            else -> savedConfig?.rightLongPress
        }
        return raw?.let { runCatching { TouchAction.valueOf(it) }.getOrNull() }
            ?: when (gesture) {
                TouchGesture.SINGLE_TAP -> TouchAction.PLAY_PAUSE
                TouchGesture.DOUBLE_TAP -> TouchAction.NEXT_TRACK
                TouchGesture.TRIPLE_TAP -> TouchAction.PREVIOUS_TRACK
                TouchGesture.LONG_PRESS -> if (caps.supportsAnc) TouchAction.ANC_MODE else TouchAction.VOICE_ASSISTANT
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("touch_studio_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("touch_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Text(
                    text = "Touch Studio",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            StatusPill(
                label = if (savedConfig?.hardwareAcknowledged == true) "Synced" else "Local Config",
                dotColor = if (savedConfig?.hardwareAcknowledged == true) SuccessGreen else WarningOrange
            )
        }

        // Visual Left / Right Earbud cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EarbudSideCard(
                title = "LEFT EARBUD",
                subtitle = session.deviceName,
                selected = selectedSideIsLeft,
                tag = "select_left_earbud",
                onClick = { selectedSideIsLeft = true },
                modifier = Modifier.weight(1f)
            )
            EarbudSideCard(
                title = "RIGHT EARBUD",
                subtitle = session.deviceName,
                selected = !selectedSideIsLeft,
                tag = "select_right_earbud",
                onClick = { selectedSideIsLeft = false },
                modifier = Modifier.weight(1f)
            )
        }

        if (!caps.supportsTouchCustomization || caps.supportedGestures.isEmpty()) {
            HonestyNoticeCard(
                title = "Touch Controls Unavailable",
                body = "${session.deviceName} does not expose configurable touch gestures over standard Bluetooth."
            )
        } else {
            BazzCard {
                Text(
                    text = if (selectedSideIsLeft) "Left Earbud Gestures" else "Right Earbud Gestures",
                    style = MaterialTheme.typography.titleMedium,
                    color = PureWhite
                )
                Spacer(modifier = Modifier.height(8.dp))

                caps.supportedGestures.forEachIndexed { index, gesture ->
                    val current = currentActionFor(selectedSideIsLeft, gesture)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingGesture = gesture }
                            .padding(vertical = 14.dp)
                            .testTag("gesture_row_${gesture.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(gesture.label, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                            Text(current.label, style = MaterialTheme.typography.bodySmall, color = IceBlue)
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Edit ${gesture.label}",
                            tint = MutedBlue
                        )
                    }
                    if (index < caps.supportedGestures.lastIndex) {
                        HorizontalDivider(color = SubtleBorderBlue.copy(alpha = 0.35f))
                    }
                }
            }

            HonestyNoticeCard(
                title = "Hardware Command Verification",
                body = "BAZZ saves your preferred gesture map locally and writes to the vendor GATT characteristic only when exposed by connected firmware. If the hardware rejects or does not expose the write channel, BAZZ reports that honestly instead of claiming success."
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    editingGesture?.let { gesture ->
        val activeAction = currentActionFor(selectedSideIsLeft, gesture)
        AlertDialog(
            onDismissRequest = { editingGesture = null },
            title = {
                Text("${if (selectedSideIsLeft) "Left" else "Right"} · ${gesture.label}")
            },
            text = {
                Column {
                    caps.supportedTouchActions.forEach { action ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdateGesture(selectedSideIsLeft, gesture, action)
                                    editingGesture = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = action == activeAction,
                                onClick = {
                                    onUpdateGesture(selectedSideIsLeft, gesture, action)
                                    editingGesture = null
                                }
                            )
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingGesture = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun EarbudSideCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.testTag(tag),
        shape = MaterialTheme.shapes.large,
        color = if (selected) PureWhite else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.5.dp,
            if (selected) PureWhite else SubtleBorderBlue.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(
                        color = if (selected) OceanBlue.copy(alpha = 0.12f) else SecondaryBlue,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Earbuds,
                    contentDescription = title,
                    tint = if (selected) OceanBlue else PureWhite,
                    modifier = Modifier.size(30.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) OceanBlue else PureWhite
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) OceanBlue.copy(alpha = 0.7f) else MutedBlue,
                maxLines = 1
            )
        }
    }
}
