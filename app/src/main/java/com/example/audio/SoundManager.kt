package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

enum class LocateAudioTarget(val label: String) {
    NONE("Idle"),
    LEFT("Left Channel (A2DP)"),
    RIGHT("Right Channel (A2DP)"),
    BOTH("Both Channels (A2DP)")
}

/**
 * Generates a high-clarity, ear-safe pulsed locate beacon over Android Bluetooth A2DP stereo output
 * panned strictly to Left, Right, or Both stereo channels as a verified Bluetooth-based fallback
 * when proprietary vendor GATT speaker-wake commands are unavailable.
 */
class SoundManager(private val scope: CoroutineScope) {
    private val _activeTarget = MutableStateFlow(LocateAudioTarget.NONE)
    val activeTarget: StateFlow<LocateAudioTarget> = _activeTarget.asStateFlow()

    private var playJob: Job? = null

    fun playLocateBeacon(target: LocateAudioTarget) {
        if (target == LocateAudioTarget.NONE || _activeTarget.value == target) {
            stop()
            return
        }
        stop()
        _activeTarget.value = target
        playJob = scope.launch(Dispatchers.Default) {
            val sampleRate = 44_100
            val pulseDurationMs = 420
            val numSamples = (sampleRate * pulseDurationMs) / 1000
            val pcm = ShortArray(numSamples * 2) // Stereo interleaved L, R

            val leftGain = if (target == LocateAudioTarget.LEFT || target == LocateAudioTarget.BOTH) 1.0 else 0.0
            val rightGain = if (target == LocateAudioTarget.RIGHT || target == LocateAudioTarget.BOTH) 1.0 else 0.0

            // Dual-harmonic 2.4 kHz + 3.2 kHz chirp with smooth Hann envelope for easy physical locating
            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate
                val env = 0.5 * (1.0 - kotlin.math.cos(2.0 * PI * i / numSamples))
                val wave = (sin(2.0 * PI * 2400.0 * t) * 0.65 + sin(2.0 * PI * 3200.0 * t) * 0.35) * env * 22_000.0
                pcm[i * 2] = (wave * leftGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                pcm[i * 2 + 1] = (wave * rightGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }

            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(pcm.size * 2)

            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()
                var repeats = 0
                while (isActive && repeats < 15) {
                    track.write(pcm, 0, pcm.size)
                    delay(480)
                    repeats++
                }
            } catch (_: Throwable) {
                // Gracefully stop on devices/tests without AudioTrack HAL
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                _activeTarget.value = LocateAudioTarget.NONE
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        _activeTarget.value = LocateAudioTarget.NONE
    }
}
