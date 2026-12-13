package com.example.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.visualization.RenderEngineMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bazzDataStore: DataStore<Preferences> by preferencesDataStore(name = "bazz_preferences")

data class UserSettings(
    val onboardingCompleted: Boolean = true,
    val useLightMode: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val leftBehindAlertsEnabled: Boolean = true,
    val backgroundMonitoringEnabled: Boolean = false,
    val highQualityAnimations: Boolean = true,
    val renderEngineMode: RenderEngineMode = RenderEngineMode.STUDIO_3D,
    val languageLabel: String = "English (System)",
    // Smart Companion Controls (matching reference UI)
    val customDeviceNickname: String = "",
    val personalizedVolume: Boolean = true,
    val conversationalAwareness: Boolean = true,
    val loudSoundReduction: Boolean = true,
    val automaticEarDetection: Boolean = true,
    val connectAutomatically: Boolean = true,
    val microphoneMode: String = "Automatic",
    val pauseMediaWhenFallingAsleep: Boolean = true,
    val headGesturesEnabled: Boolean = true,
    val offListeningModeEnabled: Boolean = false,
    val answerCallGesture: String = "Press Once",
    val muteUnmuteGesture: String = "Press Twice",
    val hangUpGesture: String = "Press Once"
)

class BazzPreferences(private val context: Context) {

    private object Keys {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val USE_LIGHT_MODE = booleanPreferencesKey("use_light_mode")
        val HAPTICS = booleanPreferencesKey("haptics_enabled")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val LEFT_BEHIND = booleanPreferencesKey("left_behind_alerts")
        val BG_MONITOR = booleanPreferencesKey("background_monitoring")
        val HIGH_ANIMATIONS = booleanPreferencesKey("high_quality_animations")
        val RENDER_MODE = stringPreferencesKey("render_engine_mode")
        val LANGUAGE = stringPreferencesKey("language_label")
        val CUSTOM_NICKNAME = stringPreferencesKey("custom_device_nickname")
        val PERSONALIZED_VOL = booleanPreferencesKey("personalized_volume")
        val CONV_AWARENESS = booleanPreferencesKey("conversational_awareness")
        val LOUD_SOUND_REDUCTION = booleanPreferencesKey("loud_sound_reduction")
        val AUTO_EAR_DETECT = booleanPreferencesKey("auto_ear_detection")
        val AUTO_CONNECT = booleanPreferencesKey("connect_automatically")
        val MIC_MODE = stringPreferencesKey("microphone_mode")
        val SLEEP_PAUSE = booleanPreferencesKey("pause_when_asleep")
        val HEAD_GESTURES = booleanPreferencesKey("head_gestures_enabled")
        val OFF_LISTENING_MODE = booleanPreferencesKey("off_listening_mode")
        val ANSWER_CALL = stringPreferencesKey("answer_call_gesture")
        val MUTE_UNMUTE = stringPreferencesKey("mute_unmute_gesture")
        val HANG_UP = stringPreferencesKey("hang_up_gesture")
    }

    val settingsFlow: Flow<UserSettings> = context.bazzDataStore.data.map { prefs ->
        val renderMode = runCatching {
            RenderEngineMode.valueOf(prefs[Keys.RENDER_MODE] ?: RenderEngineMode.STUDIO_3D.name)
        }.getOrDefault(RenderEngineMode.STUDIO_3D)
        UserSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_DONE] ?: true,
            useLightMode = prefs[Keys.USE_LIGHT_MODE] ?: false,
            hapticsEnabled = prefs[Keys.HAPTICS] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            leftBehindAlertsEnabled = prefs[Keys.LEFT_BEHIND] ?: true,
            backgroundMonitoringEnabled = prefs[Keys.BG_MONITOR] ?: false,
            highQualityAnimations = prefs[Keys.HIGH_ANIMATIONS] ?: true,
            renderEngineMode = renderMode,
            languageLabel = prefs[Keys.LANGUAGE] ?: "English (System)",
            customDeviceNickname = prefs[Keys.CUSTOM_NICKNAME] ?: "",
            personalizedVolume = prefs[Keys.PERSONALIZED_VOL] ?: true,
            conversationalAwareness = prefs[Keys.CONV_AWARENESS] ?: true,
            loudSoundReduction = prefs[Keys.LOUD_SOUND_REDUCTION] ?: true,
            automaticEarDetection = prefs[Keys.AUTO_EAR_DETECT] ?: true,
            connectAutomatically = prefs[Keys.AUTO_CONNECT] ?: true,
            microphoneMode = prefs[Keys.MIC_MODE] ?: "Automatic",
            pauseMediaWhenFallingAsleep = prefs[Keys.SLEEP_PAUSE] ?: true,
            headGesturesEnabled = prefs[Keys.HEAD_GESTURES] ?: true,
            offListeningModeEnabled = prefs[Keys.OFF_LISTENING_MODE] ?: false,
            answerCallGesture = prefs[Keys.ANSWER_CALL] ?: "Press Once",
            muteUnmuteGesture = prefs[Keys.MUTE_UNMUTE] ?: "Press Twice",
            hangUpGesture = prefs[Keys.HANG_UP] ?: "Press Once"
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.bazzDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
    }

    suspend fun setUseLightMode(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.USE_LIGHT_MODE] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.HAPTICS] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }

    suspend fun setLeftBehindAlertsEnabled(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.LEFT_BEHIND] = enabled }
    }

    suspend fun setBackgroundMonitoringEnabled(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.BG_MONITOR] = enabled }
    }

    suspend fun setHighQualityAnimations(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.HIGH_ANIMATIONS] = enabled }
    }

    suspend fun setRenderEngineMode(mode: RenderEngineMode) {
        context.bazzDataStore.edit { it[Keys.RENDER_MODE] = mode.name }
    }

    suspend fun setLanguageLabel(label: String) {
        context.bazzDataStore.edit { it[Keys.LANGUAGE] = label }
    }

    suspend fun setCustomDeviceNickname(name: String) {
        context.bazzDataStore.edit { it[Keys.CUSTOM_NICKNAME] = name.trim() }
    }

    suspend fun setPersonalizedVolume(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.PERSONALIZED_VOL] = enabled }
    }

    suspend fun setConversationalAwareness(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.CONV_AWARENESS] = enabled }
    }

    suspend fun setLoudSoundReduction(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.LOUD_SOUND_REDUCTION] = enabled }
    }

    suspend fun setAutomaticEarDetection(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.AUTO_EAR_DETECT] = enabled }
    }

    suspend fun setConnectAutomatically(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.AUTO_CONNECT] = enabled }
    }

    suspend fun setMicrophoneMode(mode: String) {
        context.bazzDataStore.edit { it[Keys.MIC_MODE] = mode }
    }

    suspend fun setPauseMediaWhenFallingAsleep(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.SLEEP_PAUSE] = enabled }
    }

    suspend fun setHeadGesturesEnabled(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.HEAD_GESTURES] = enabled }
    }

    suspend fun setOffListeningModeEnabled(enabled: Boolean) {
        context.bazzDataStore.edit { it[Keys.OFF_LISTENING_MODE] = enabled }
    }

    suspend fun setAnswerCallGesture(value: String) {
        context.bazzDataStore.edit { it[Keys.ANSWER_CALL] = value }
    }

    suspend fun setMuteUnmuteGesture(value: String) {
        context.bazzDataStore.edit { it[Keys.MUTE_UNMUTE] = value }
    }

    suspend fun setHangUpGesture(value: String) {
        context.bazzDataStore.edit { it[Keys.HANG_UP] = value }
    }
}
