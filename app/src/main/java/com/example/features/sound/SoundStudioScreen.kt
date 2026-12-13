package com.example.features.sound

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.NoiseAware
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.audio.AudioProcessingMode
import com.example.audio.BuiltInEqPresets
import com.example.audio.EqPresetModel
import com.example.audio.EqualizerUiState
import com.example.deviceengine.ActiveDeviceSession
import com.example.deviceengine.AncIntensity
import com.example.deviceengine.AncMode
import com.example.ui.components.BazzCard
import com.example.ui.components.BazzSectionHeader
import com.example.ui.components.HonestyNoticeCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.DeepOcean
import com.example.ui.theme.IceBlue
import com.example.ui.theme.LightBlue
import com.example.ui.theme.MutedBlue
import com.example.ui.theme.OceanBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SecondaryBlue
import com.example.ui.theme.SubtleBorderBlue
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningOrange

@Composable
fun SoundStudioScreen(
    session: ActiveDeviceSession,
    eqState: EqualizerUiState,
    customPresets: List<EqPresetModel>,
    onSelectAncMode: (AncMode, AncIntensity) -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onBandChange: (Int, Float) -> Unit,
    onApplyPreset: (EqPresetModel) -> Unit,
    onResetEq: () -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onRenameCustomPreset: (Long, String) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onBassBoostChange: (Float) -> Unit,
    onSpatialChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<EqPresetModel?>(null) }
    var presetNameInput by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag("sound_studio_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BazzSectionHeader(
            title = "Sound Studio",
            subtitle = "${session.deviceName} · Acoustic Environment",
            trailing = {
                StatusPill(
                    label = if (eqState.processingMode == AudioProcessingMode.ANDROID_DSP) "Android DSP" else "Saved Local",
                    dotColor = if (eqState.processingMode == AudioProcessingMode.ANDROID_DSP) SuccessGreen else WarningOrange
                )
            }
        )

        // ANC & TRANSPARENCY — ONLY shown on devices with ANC hardware (e.g. OPPO Enco Air5)
        if (session.capabilities.supportsAnc) {
            BazzCard(modifier = Modifier.testTag("anc_control_section")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NoiseAware,
                            contentDescription = "Noise Control",
                            tint = PureWhite
                        )
                        Text(
                            text = "Noise Control",
                            style = MaterialTheme.typography.titleMedium,
                            color = PureWhite
                        )
                    }
                    Text(
                        text = session.activeAncMode.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = IceBlue
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Premium horizontal pill selector
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = DeepOcean.copy(alpha = 0.78f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            AncMode.OFF to "Off",
                            AncMode.NOISE_CANCELLATION to "ANC",
                            AncMode.TRANSPARENCY to "Aware",
                            AncMode.ADAPTIVE_ANC to "Adaptive"
                        ).forEach { (mode, shortLabel) ->
                            val selected = session.activeAncMode == mode
                            Surface(
                                onClick = { onSelectAncMode(mode, session.ancIntensity) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) PureWhite else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("anc_mode_${mode.name}")
                            ) {
                                Text(
                                    text = shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) OceanBlue else MutedBlue,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )
                            }
                        }
                    }
                }

                if (session.capabilities.supportsAncIntensity &&
                    (session.activeAncMode == AncMode.NOISE_CANCELLATION || session.activeAncMode == AncMode.ADAPTIVE_ANC)
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "ANC Intensity",
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedBlue
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AncIntensity.entries.forEach { level ->
                            val selected = session.ancIntensity == level
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectAncMode(session.activeAncMode, level) },
                                label = { Text(level.label) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("anc_intensity_${level.name}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PureWhite,
                                    selectedLabelColor = OceanBlue,
                                    containerColor = SecondaryBlue.copy(alpha = 0.55f),
                                    labelColor = PureWhite
                                )
                            )
                        }
                    }
                }

                session.ancStatusNote?.let { note ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = WarningOrange
                    )
                }
            }
        }

        // 10-BAND EQUALIZER STUDIO
        BazzCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Equalizer",
                        tint = PureWhite
                    )
                    Column {
                        Text("10-Band Equalizer", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                        Text(eqState.activePresetName, style = MaterialTheme.typography.labelSmall, color = IceBlue)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onResetEq,
                        modifier = Modifier.testTag("eq_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset Equalizer",
                            tint = MutedBlue
                        )
                    }
                    Switch(
                        checked = eqState.isEnabled,
                        onCheckedChange = onToggleEq,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OceanBlue,
                            checkedTrackColor = PureWhite
                        ),
                        modifier = Modifier.testTag("eq_enable_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Smooth frequency curve visualization
            EqualizerCurveCanvas(
                gainsDb = eqState.bandGainsDb,
                enabled = eqState.isEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Preset chips (Built-in + Save Custom)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BuiltInEqPresets.presets.forEach { preset ->
                    val active = eqState.activePresetName == preset.name
                    FilterChip(
                        selected = active,
                        onClick = { onApplyPreset(preset) },
                        label = { Text(preset.name, style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PureWhite,
                            selectedLabelColor = OceanBlue,
                            containerColor = SecondaryBlue.copy(alpha = 0.55f),
                            labelColor = PureWhite
                        ),
                        modifier = Modifier.testTag("eq_preset_${preset.name}")
                    )
                }
                Surface(
                    onClick = {
                        presetNameInput = ""
                        showSaveDialog = true
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = DeepOcean,
                    border = BorderStroke(1.dp, LightBlue.copy(alpha = 0.65f)),
                    modifier = Modifier.testTag("save_custom_preset_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Save Custom Preset",
                            tint = PureWhite,
                            modifier = Modifier.size(16.dp)
                        )
                        Text("Save Preset", style = MaterialTheme.typography.labelMedium, color = PureWhite)
                    }
                }
            }

            // Custom saved presets management (Edit/Rename/Delete)
            if (customPresets.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text("Your Saved Presets", style = MaterialTheme.typography.labelMedium, color = MutedBlue)
                Spacer(modifier = Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    customPresets.forEach { preset ->
                        val active = eqState.activePresetName == preset.name
                        Surface(
                            onClick = { onApplyPreset(preset) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) SecondaryBlue else DeepOcean.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(preset.name, style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                                Row {
                                    IconButton(
                                        onClick = {
                                            presetNameInput = preset.name
                                            renameTarget = preset
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Rename Preset",
                                            tint = MutedBlue,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteCustomPreset(preset.id) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Delete,
                                            contentDescription = "Delete Preset",
                                            tint = MutedBlue,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 10 individually adjustable frequency sliders
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BuiltInEqPresets.frequencyLabels.forEachIndexed { idx, freq ->
                    val gain = eqState.bandGainsDb.getOrElse(idx) { 0f }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = freq,
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedBlue,
                            modifier = Modifier.width(46.dp)
                        )
                        Slider(
                            value = gain,
                            onValueChange = { onBandChange(idx, it) },
                            valueRange = -12f..12f,
                            enabled = eqState.isEnabled,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("eq_slider_$idx"),
                            colors = SliderDefaults.colors(
                                thumbColor = PureWhite,
                                activeTrackColor = IceBlue,
                                inactiveTrackColor = DeepOcean
                            )
                        )
                        Text(
                            text = "${if (gain >= 0f) "+" else ""}${"%.1f".format(gain)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = PureWhite,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(38.dp)
                        )
                    }
                }
            }
        }

        // Bass Enhancement & Spatial Audio (Android AudioFX DSP)
        BazzCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SurroundSound,
                    contentDescription = "Audio Enhancements",
                    tint = PureWhite
                )
                Text("Audio Enhancements", style = MaterialTheme.typography.titleMedium, color = PureWhite)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Bass Enhancement", style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                Text("${(eqState.bassBoostStrength * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = IceBlue)
            }
            Slider(
                value = eqState.bassBoostStrength,
                onValueChange = onBassBoostChange,
                colors = SliderDefaults.colors(
                    thumbColor = PureWhite,
                    activeTrackColor = LightBlue,
                    inactiveTrackColor = DeepOcean
                ),
                modifier = Modifier.testTag("bass_boost_slider")
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hearing,
                        contentDescription = null,
                        tint = MutedBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text("Spatial Soundstage", style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                        Text(
                            "Android Virtualizer audio effect",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedBlue
                        )
                    }
                }
                Switch(
                    checked = eqState.spatialVirtualizerEnabled,
                    onCheckedChange = onSpatialChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = OceanBlue,
                        checkedTrackColor = PureWhite
                    ),
                    modifier = Modifier.testTag("spatial_audio_switch")
                )
            }
        }

        // Explicit DSP transparency card
        HonestyNoticeCard(
            title = eqState.processingMode.label,
            body = eqState.processingMode.detail
        )

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Custom EQ Preset") },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    label = { Text("Preset Name") },
                    singleLine = true,
                    modifier = Modifier.testTag("preset_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveCustomPreset(presetNameInput)
                        showSaveDialog = false
                    },
                    modifier = Modifier.testTag("confirm_save_preset_btn")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Preset") },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    label = { Text("New Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameCustomPreset(target.id, presetNameInput)
                        renameTarget = null
                    }
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EqualizerCurveCanvas(
    gainsDb: List<Float>,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = DeepOcean.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, SubtleBorderBlue.copy(alpha = 0.45f))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            val w = size.width
            val h = size.height
            val midY = h * 0.5f

            // Reference dB guide lines (+6, 0, -6)
            listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                drawLine(
                    color = SubtleBorderBlue.copy(alpha = if (frac == 0.5f) 0.55f else 0.25f),
                    start = Offset(0f, h * frac),
                    end = Offset(w, h * frac),
                    strokeWidth = 1.dp.toPx()
                )
            }

            if (gainsDb.size < 2) return@Canvas
            val stepX = w / (gainsDb.size - 1)
            val points = gainsDb.mapIndexed { i, db ->
                val norm = (db / 12f).coerceIn(-1f, 1f)
                Offset(i * stepX, midY - norm * (h * 0.42f))
            }

            val linePath = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 0 until points.size - 1) {
                    val p0 = points[i]
                    val p1 = points[i + 1]
                    val cx = (p0.x + p1.x) * 0.5f
                    cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                }
            }

            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(points.last().x, h)
                lineTo(points.first().x, h)
                close()
            }

            val strokeColor = if (enabled) PureWhite else MutedBlue.copy(alpha = 0.45f)
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        LightBlue.copy(alpha = if (enabled) 0.38f else 0.12f),
                        Color.Transparent
                    )
                )
            )
            drawPath(
                path = linePath,
                color = strokeColor,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
            )

            points.forEach { pt ->
                drawCircle(
                    color = strokeColor,
                    radius = 3.2.dp.toPx(),
                    center = pt
                )
            }
        }
    }
}
