package com.example.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EqPresetModel(
    val id: Long = 0,
    val name: String,
    val bandGainsDb: List<Float>, // 10 bands: 31Hz .. 16kHz in [-12f..+12f]
    val isBuiltIn: Boolean = false
)

enum class AudioProcessingMode(val label: String, val detail: String) {
    ANDROID_DSP(
        label = "Android Audio DSP",
        detail = "Processed locally via Android AudioFX session. Hardware earbud DSP is locked behind manufacturer protocol."
    ),
    UNAVAILABLE(
        label = "Preview Only (AudioFX Restricted)",
        detail = "Android global audio session EQ is unavailable on this device ROM; preset values are saved locally."
    )
}

data class EqualizerUiState(
    val isEnabled: Boolean = true,
    val activePresetName: String = "Balanced",
    val bandGainsDb: List<Float> = List(10) { 0f },
    val bassBoostStrength: Float = 0f, // 0f..1f
    val spatialVirtualizerEnabled: Boolean = false,
    val processingMode: AudioProcessingMode = AudioProcessingMode.ANDROID_DSP,
    val hardwareBandCount: Int = 5
)

object BuiltInEqPresets {
    val frequencyLabels = listOf(
        "31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz",
        "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz"
    )

    val presets: List<EqPresetModel> = listOf(
        EqPresetModel(-1, "Balanced", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), true),
        EqPresetModel(-2, "Bass Boost", listOf(6.5f, 5.5f, 4.0f, 1.5f, 0f, -0.5f, 0f, 1.0f, 1.5f, 1.0f), true),
        EqPresetModel(-3, "Vocal", listOf(-2.0f, -1.5f, 0f, 1.5f, 3.5f, 4.5f, 3.5f, 2.0f, 0.5f, -1.0f), true),
        EqPresetModel(-4, "Treble", listOf(-1.0f, -0.5f, 0f, 0f, 0.5f, 1.5f, 3.0f, 4.5f, 5.5f, 6.0f), true),
        EqPresetModel(-5, "Podcast", listOf(-4.0f, -3.0f, -1.0f, 2.0f, 4.0f, 4.5f, 3.0f, 1.5f, -1.0f, -2.5f), true),
        EqPresetModel(-6, "Classical", listOf(2.5f, 2.0f, 1.0f, 0.5f, -0.5f, 0f, 1.5f, 2.5f, 3.5f, 3.0f), true)
    )

    fun parseCsv(csv: String): List<Float> {
        val parsed = csv.split(",").mapNotNull { it.trim().toFloatOrNull()?.coerceIn(-12f, 12f) }
        return if (parsed.size == 10) parsed else List(10) { 0f }
    }

    fun toCsv(gains: List<Float>): String = gains.take(10).joinToString(",") { "%.1f".format(it) }
}

/**
 * Native Android AudioFX 10-band equalizer engine mapping 10 UI bands onto the device's
 * hardware Android Equalizer, BassBoost, and Virtualizer safely without crashing if the
 * audio HAL restricts session 0.
 */
class EqualizerEngine {
    private var androidEqualizer: Equalizer? = null
    private var androidBassBoost: BassBoost? = null
    private var androidVirtualizer: Virtualizer? = null

    private val _uiState = MutableStateFlow(EqualizerUiState())
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()

    init {
        attachAudioEffects()
    }

    private fun attachAudioEffects() {
        try {
            val eq = Equalizer(0, 0).apply { enabled = true }
            androidEqualizer = eq
            androidBassBoost = runCatching { BassBoost(0, 0) }.getOrNull()
            androidVirtualizer = runCatching { Virtualizer(0, 0) }.getOrNull()
            _uiState.value = _uiState.value.copy(
                processingMode = AudioProcessingMode.ANDROID_DSP,
                hardwareBandCount = eq.numberOfBands.toInt()
            )
        } catch (_: Throwable) {
            _uiState.value = _uiState.value.copy(
                processingMode = AudioProcessingMode.UNAVAILABLE,
                hardwareBandCount = 0
            )
        }
    }

    fun setEnabled(enabled: Boolean) {
        runCatching { androidEqualizer?.enabled = enabled }
        _uiState.value = _uiState.value.copy(isEnabled = enabled)
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..9) return
        val clamped = gainDb.coerceIn(-12f, 12f)
        val updated = _uiState.value.bandGainsDb.toMutableList().apply { this[bandIndex] = clamped }
        _uiState.value = _uiState.value.copy(
            bandGainsDb = updated,
            activePresetName = "Custom"
        )
        applyToAndroidEqualizer(updated)
    }

    fun applyPreset(preset: EqPresetModel) {
        val gains = if (preset.bandGainsDb.size == 10) preset.bandGainsDb else List(10) { 0f }
        _uiState.value = _uiState.value.copy(
            bandGainsDb = gains,
            activePresetName = preset.name
        )
        applyToAndroidEqualizer(gains)
    }

    fun resetToBalanced() {
        applyPreset(BuiltInEqPresets.presets.first())
    }

    fun setBassBoost(strength: Float) {
        val clamped = strength.coerceIn(0f, 1f)
        _uiState.value = _uiState.value.copy(bassBoostStrength = clamped)
        runCatching {
            androidBassBoost?.apply {
                enabled = clamped > 0.02f
                if (strengthSupported) {
                    setStrength((clamped * 1000f).toInt().toShort())
                }
            }
        }
    }

    fun setSpatialVirtualizer(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(spatialVirtualizerEnabled = enabled)
        runCatching {
            androidVirtualizer?.apply {
                this.enabled = enabled
                if (strengthSupported) {
                    setStrength(if (enabled) 750.toShort() else 0.toShort())
                }
            }
        }
    }

    private fun applyToAndroidEqualizer(tenBandGainsDb: List<Float>) {
        val eq = androidEqualizer ?: return
        runCatching {
            val bands = eq.numberOfBands.toInt()
            if (bands <= 0) return
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            for (b in 0 until bands) {
                val startIdx = (b * 10) / bands
                val endIdx = (((b + 1) * 10) / bands).coerceAtLeast(startIdx + 1).coerceAtMost(10)
                val avgDb = tenBandGainsDb.subList(startIdx, endIdx).average().toFloat()
                val millibels = (avgDb * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(b.toShort(), millibels)
            }
        }
    }

    fun release() {
        runCatching { androidEqualizer?.release() }
        runCatching { androidBassBoost?.release() }
        runCatching { androidVirtualizer?.release() }
        androidEqualizer = null
        androidBassBoost = null
        androidVirtualizer = null
    }
}
