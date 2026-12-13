package com.example.features.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.NoiseAware
import androidx.compose.material.icons.rounded.NoiseControlOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.database.TouchConfigEntity
import com.example.core.database.UserSettings
import com.example.deviceengine.ActiveDeviceSession
import com.example.deviceengine.AncIntensity
import com.example.deviceengine.AncMode
import com.example.deviceengine.ConnectionStatus
import com.example.deviceengine.SupportedDeviceModel
import com.example.deviceengine.TouchAction
import com.example.ui.components.IosGroupDivider
import com.example.ui.components.IosGroupedCard
import com.example.ui.components.IosToggleRow
import com.example.ui.components.IosValueRow
import com.example.ui.theme.AppleGreen
import com.example.ui.theme.AppleOrange
import com.example.ui.theme.AppleRed
import com.example.ui.theme.DarkCardSurface
import com.example.ui.theme.DarkElevatedSurface
import com.example.ui.theme.DarkPillActive
import com.example.ui.theme.MutedGray
import com.example.ui.theme.OledBlack
import com.example.ui.theme.PureWhite
import com.example.visualization.DeviceRenderer
import com.example.visualization.DeviceVisualState
import com.example.visualization.rememberCaseController

@Composable
fun HomeDashboardScreen(
    session: ActiveDeviceSession,
    settings: UserSettings,
    touchConfig: TouchConfigEntity?,
    onOpenDiscovery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFind: () -> Unit,
    onOpenSound: () -> Unit,
    onOpenTouch: () -> Unit,
    onOpenHeadTracking: () -> Unit,
    onOpenDeviceDetails: () -> Unit,
    onSelectPreviewModel: (SupportedDeviceModel) -> Unit,
    onSelectVisualState: (DeviceVisualState) -> Unit,
    onToggleRenderMode: () -> Unit,
    onSelectAncMode: (AncMode, AncIntensity) -> Unit,
    onRenameDevice: (String) -> Unit,
    onTogglePersonalizedVolume: (Boolean) -> Unit,
    onToggleConversationalAwareness: (Boolean) -> Unit,
    onToggleLoudSoundReduction: (Boolean) -> Unit,
    onToggleAutomaticEarDetection: (Boolean) -> Unit,
    onToggleConnectAutomatically: (Boolean) -> Unit,
    onSelectMicMode: (String) -> Unit,
    onTogglePauseWhenAsleep: (Boolean) -> Unit,
    onToggleOffListeningMode: (Boolean) -> Unit,
    onSelectAnswerCall: (String) -> Unit,
    onSelectMuteUnmute: (String) -> Unit,
    onSelectHangUp: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val caseController = rememberCaseController()
    var show3DHero by remember { mutableStateOf(false) }
    var showQuickConnectPopup by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember(settings.customDeviceNickname, session.deviceName) {
        mutableStateOf(settings.customDeviceNickname.ifBlank { session.deviceName })
    }
    var pickerTitle by remember { mutableStateOf<String?>(null) }
    var pickerOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var pickerSelected by remember { mutableStateOf("") }
    var pickerCallback by remember { mutableStateOf<(String) -> Unit>({}) }

    val isConnected = session.connectionStatus == ConnectionStatus.CONNECTED
    val displayName = if (isConnected) {
        session.deviceName
    } else {
        settings.customDeviceNickname.ifBlank { session.deviceName }
    }
    val leftPressLabel = touchConfig?.leftLongPress?.let {
        runCatching { TouchAction.valueOf(it).label }.getOrNull()
    } ?: if (session.capabilities.supportsAnc) "Listening Mode" else "Voice Assistant"
    val rightPressLabel = touchConfig?.rightLongPress?.let {
        runCatching { TouchAction.valueOf(it).label }.getOrNull()
    } ?: "Voice Assistant"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("home_dashboard_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // TOP BAR matching Panel 2: Discovery button | Centered Device Title | Popup + Settings buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onOpenDiscovery,
                modifier = Modifier
                    .size(38.dp)
                    .background(DarkCardSurface, CircleShape)
                    .testTag("home_discovery_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.BluetoothSearching,
                    contentDescription = "Discover & Pair Devices",
                    tint = PureWhite,
                    modifier = Modifier.size(19.dp)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
                    .clickable { onOpenDiscovery() }
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1
                )
                val statusDetail = when (session.connectionStatus) {
                    ConnectionStatus.CONNECTED -> buildString {
                        append("Connected")
                        session.activeProfileLabel?.let { append(" · $it") }
                        session.liveRssiDbm?.let { append(" · ${it} dBm") }
                    }
                    else -> session.connectionStatus.label
                }
                Text(
                    text = statusDetail,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (session.connectionStatus == ConnectionStatus.CONNECTED) AppleGreen else MutedGray,
                    maxLines = 1
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = { showQuickConnectPopup = true },
                    modifier = Modifier
                        .size(38.dp)
                        .background(DarkCardSurface, CircleShape)
                        .testTag("open_quick_popup_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = "Quick Status Card",
                        tint = PureWhite,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(38.dp)
                        .background(DarkCardSurface, CircleShape)
                        .testTag("home_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = PureWhite,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // Device model switcher strip when inspecting/unpaired
        if (session.connectionStatus != ConnectionStatus.CONNECTED) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DarkCardSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        SupportedDeviceModel.ONEPLUS_NORD_BUDS_3R,
                        SupportedDeviceModel.OPPO_ENCO_AIR5
                    ).forEach { model ->
                        val selected = session.model == model
                        Surface(
                            onClick = { onSelectPreviewModel(model) },
                            shape = RoundedCornerShape(11.dp),
                            color = if (selected) DarkPillActive else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("switch_model_${model.id}")
                        ) {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) PureWhite else MutedGray,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // HERO PRODUCT SHOWCASE: Real official downloaded PNG photo + instant 3D toggle!
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (show3DHero) 300.dp else 210.dp)
                .testTag("device_3d_viewport"),
            contentAlignment = Alignment.Center
        ) {
            if (show3DHero) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = DarkCardSurface,
                    modifier = Modifier.fillMaxSize()
                ) {
                    DeviceRenderer(
                        model = session.model.modelAsset,
                        visualState = session.visualState,
                        telemetrySource = session.telemetrySource,
                        controller = caseController,
                        renderMode = settings.renderEngineMode,
                        enableAnimations = settings.highQualityAnimations,
                        onToggleRenderMode = onToggleRenderMode,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                Image(
                    painter = painterResource(id = productDrawableFor(session.model)),
                    contentDescription = displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(188.dp)
                        .clickable { showQuickConnectPopup = true }
                )
            }

            // Sleek corner toggle pill between Real Photo & Interactive 3D
            Surface(
                onClick = { show3DHero = !show3DHero },
                shape = RoundedCornerShape(50),
                color = DarkCardSurface.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .testTag("toggle_photo_3d_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ViewInAr,
                        contentDescription = "Switch Photo or 3D View",
                        tint = PureWhite,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (show3DHero) "Photo" else "3D View",
                        style = MaterialTheme.typography.labelSmall,
                        color = PureWhite
                    )
                }
            }
        }

        // 3D Animation States strip when 3D view is active
        if (show3DHero) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 8.dp)
            ) {
                items(DeviceVisualState.entries) { state ->
                    val selected = session.visualState == state
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectVisualState(state) },
                        label = { Text(state.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PureWhite,
                            selectedLabelColor = OledBlack,
                            containerColor = DarkCardSurface,
                            labelColor = PureWhite
                        )
                    )
                }
            }
        }

        // CIRCULAR BATTERY RINGS (matching Panel 2's sleek green ring gauge!)
        val leftPct = session.battery.left.percentage ?: session.battery.combinedHfpPercent
        val rightPct = session.battery.right.percentage ?: session.battery.combinedHfpPercent
        val casePct = session.battery.caseBattery.percentage
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            CircularBatteryGauge(
                label = "Left",
                percent = leftPct,
                isCharging = session.battery.left.isCharging == true
            )
            CircularBatteryGauge(
                label = "Right",
                percent = rightPct,
                isCharging = session.battery.right.isCharging == true
            )
            CircularBatteryGauge(
                label = "Case",
                percent = casePct,
                isCharging = session.battery.caseBattery.isCharging == true
            )
        }

        // GROUP 1: Name + Sound Studio (Hearing & EQ)
        IosGroupedCard {
            IosValueRow(
                title = "Name",
                value = displayName,
                tag = "row_device_name",
                onClick = {
                    renameText = displayName
                    showRenameDialog = true
                }
            )
        }

        IosGroupedCard {
            IosValueRow(
                title = "Sound Studio & EQ",
                value = "10-Band",
                tag = "quick_action_sound",
                onClick = onOpenSound
            )
        }

        // LISTENING MODE SEGMENTED CONTROL (matching Panel 2!)
        if (session.capabilities.supportsAnc) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Listening Mode",
                    style = MaterialTheme.typography.labelMedium,
                    color = MutedGray,
                    modifier = Modifier.padding(start = 12.dp)
                )
                val modes = buildList {
                    if (settings.offListeningModeEnabled) {
                        add(Triple(AncMode.OFF, "Off", Icons.Rounded.NoiseControlOff))
                    }
                    add(Triple(AncMode.TRANSPARENCY, "Transparency", Icons.Rounded.Hearing))
                    add(Triple(AncMode.ADAPTIVE_ANC, "Adaptive", Icons.Rounded.AutoAwesome))
                    add(Triple(AncMode.NOISE_CANCELLATION, "Noise Cancellation", Icons.Rounded.NoiseAware))
                }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = DarkCardSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_listening_mode_bar")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        modes.forEach { (mode, label, icon) ->
                            val selected = session.activeAncMode == mode
                            ListeningModeSegment(
                                icon = icon,
                                label = label,
                                selected = selected,
                                tag = "home_anc_${mode.name}",
                                onClick = { onSelectAncMode(mode, session.ancIntensity) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // PRESS AND HOLD EARBUDS (matching Panel 2!)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Press and Hold Earbuds",
                style = MaterialTheme.typography.labelMedium,
                color = MutedGray,
                modifier = Modifier.padding(start = 12.dp)
            )
            IosGroupedCard {
                IosValueRow(
                    title = "Left",
                    value = leftPressLabel,
                    tag = "quick_action_touch",
                    onClick = onOpenTouch
                )
                IosGroupDivider()
                IosValueRow(
                    title = "Right",
                    value = rightPressLabel,
                    onClick = onOpenTouch
                )
            }
        }

        // CALL CONTROLS (matching Panel 2!)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Call Controls",
                style = MaterialTheme.typography.labelMedium,
                color = MutedGray,
                modifier = Modifier.padding(start = 12.dp)
            )
            IosGroupedCard {
                IosValueRow(
                    title = "Answer call",
                    value = settings.answerCallGesture,
                    onClick = {
                        pickerTitle = "Answer Call"
                        pickerOptions = listOf("Press Once", "Press Twice")
                        pickerSelected = settings.answerCallGesture
                        pickerCallback = onSelectAnswerCall
                    }
                )
                IosGroupDivider()
                IosValueRow(
                    title = "Mute/Unmute",
                    value = settings.muteUnmuteGesture,
                    onClick = {
                        pickerTitle = "Mute / Unmute"
                        pickerOptions = listOf("Press Once", "Press Twice")
                        pickerSelected = settings.muteUnmuteGesture
                        pickerCallback = onSelectMuteUnmute
                    }
                )
                IosGroupDivider()
                IosValueRow(
                    title = "Hang Up",
                    value = settings.hangUpGesture,
                    onClick = {
                        pickerTitle = "Hang Up"
                        pickerOptions = listOf("Press Once", "Press Twice")
                        pickerSelected = settings.hangUpGesture
                        pickerCallback = onSelectHangUp
                    }
                )
            }
        }

        // AUDIO SMART CONTROLS (matching Panel 3!)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Audio",
                style = MaterialTheme.typography.labelMedium,
                color = MutedGray,
                modifier = Modifier.padding(start = 12.dp)
            )
            IosGroupedCard {
                IosToggleRow(
                    title = "Personalized Volume",
                    subtitle = "Adjusts the volume of media in response to your environment.",
                    checked = settings.personalizedVolume,
                    tag = "toggle_personalized_volume",
                    onCheckedChange = onTogglePersonalizedVolume
                )
                IosGroupDivider()
                IosToggleRow(
                    title = "Conversational Awareness",
                    subtitle = "Lowers media volume and reduces background noise when you start speaking to other people.",
                    checked = settings.conversationalAwareness,
                    tag = "toggle_conversational_awareness",
                    onCheckedChange = onToggleConversationalAwareness
                )
                IosGroupDivider()
                IosToggleRow(
                    title = "Loud Sound Reduction",
                    subtitle = "Applies real Android output limiting to reduce exposure to loud environmental audio peaks.",
                    checked = settings.loudSoundReduction,
                    tag = "toggle_loud_sound_reduction",
                    onCheckedChange = onToggleLoudSoundReduction
                )
                IosGroupDivider()
                IosValueRow(
                    title = "Adaptive Audio",
                    value = "Studio",
                    onClick = onOpenSound
                )
            }
        }

        // DETECTION & AUTO-CONNECT (matching Panel 3!)
        IosGroupedCard {
            IosToggleRow(
                title = "Automatic Ear Detection",
                checked = settings.automaticEarDetection,
                tag = "toggle_auto_ear_detection",
                onCheckedChange = onToggleAutomaticEarDetection
            )
            IosGroupDivider()
            IosToggleRow(
                title = "Connect to this device automatically",
                subtitle = "When enabled, earbuds automatically reconnect to this phone whenever they are nearby and ready.",
                checked = settings.connectAutomatically,
                tag = "toggle_connect_automatically",
                onCheckedChange = onToggleConnectAutomatically
            )
        }

        // MICROPHONE MODE & SLEEP AUTO-PAUSE (matching Panel 3!)
        IosGroupedCard {
            IosValueRow(
                title = "Microphone Mode",
                value = settings.microphoneMode,
                tag = "row_microphone_mode",
                onClick = {
                    pickerTitle = "Microphone Mode"
                    pickerOptions = listOf("Automatic", "Always Left", "Always Right")
                    pickerSelected = settings.microphoneMode
                    pickerCallback = onSelectMicMode
                }
            )
        }

        IosGroupedCard {
            IosToggleRow(
                title = "Pause media when falling asleep",
                checked = settings.pauseMediaWhenFallingAsleep,
                tag = "toggle_sleep_pause",
                onCheckedChange = onTogglePauseWhenAsleep
            )
        }

        // HEAD GESTURES -> LIVE HEAD TRACKING PANEL 4 + FIND MY EARBUDS + DEVICE DETAILS
        IosGroupedCard {
            IosValueRow(
                title = "Head Gestures",
                value = if (settings.headGesturesEnabled) "On" else "Off",
                tag = "row_head_gestures",
                onClick = onOpenHeadTracking
            )
            IosGroupDivider()
            IosValueRow(
                title = "Find My Earbuds",
                value = "Radar & Map",
                tag = "quick_action_find",
                onClick = onOpenFind
            )
            IosGroupDivider()
            IosValueRow(
                title = "Device Info & Capabilities",
                value = session.manufacturer,
                tag = "quick_action_details",
                onClick = onOpenDeviceDetails
            )
        }

        // OFF LISTENING MODE (matching bottom of Panel 3!)
        if (session.capabilities.supportsAnc) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IosGroupedCard {
                    IosToggleRow(
                        title = "Off Listening Mode",
                        checked = settings.offListeningModeEnabled,
                        tag = "toggle_off_listening_mode",
                        onCheckedChange = onToggleOffListeningMode
                    )
                }
                Text(
                    text = "When this is on, the Listening Mode controls will include an \"Off\" option, which turns off noise control and uses passive isolation only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedGray,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    // Panel 1 Quick Connect Popup Sheet
    if (showQuickConnectPopup) {
        QuickConnectPopupCard(
            displayName = displayName,
            session = session,
            onDismiss = { showQuickConnectPopup = false }
        )
    }

    // Custom Device Rename Dialog
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Device Name") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Nickname") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameDevice(renameText)
                        showRenameDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Selection Picker Dialog (Call Controls / Microphone Mode)
    pickerTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { pickerTitle = null },
            title = { Text(title) },
            text = {
                Column {
                    pickerOptions.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pickerCallback(option)
                                    pickerTitle = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = option == pickerSelected,
                                onClick = {
                                    pickerCallback(option)
                                    pickerTitle = null
                                }
                            )
                            Text(option, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerTitle = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun CircularBatteryGauge(
    label: String,
    percent: Int?,
    isCharging: Boolean
) {
    val ringColor = when {
        percent == null -> DarkElevatedSurface
        percent <= 20 -> AppleRed
        isCharging -> AppleOrange
        else -> AppleGreen
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier.size(46.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 3.5.dp.toPx()
                drawCircle(
                    color = DarkElevatedSurface,
                    style = Stroke(width = stroke)
                )
                if (percent != null) {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * (percent / 100f).coerceIn(0f, 1f),
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
            }
            Text(
                text = percent?.let { "$it%" } ?: "—",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = PureWhite
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MutedGray
        )
    }
}

@Composable
private fun ListeningModeSegment(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) DarkPillActive else Color.Transparent,
        modifier = modifier.testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) PureWhite else MutedGray,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) PureWhite else MutedGray,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}
