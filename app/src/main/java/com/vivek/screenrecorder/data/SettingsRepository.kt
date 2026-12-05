package com.vivek.screenrecorder.data

import android.content.Context
import com.vivek.screenrecorder.model.AudioSourceOption
import com.vivek.screenrecorder.model.BitrateOption
import com.vivek.screenrecorder.model.CountdownOption
import com.vivek.screenrecorder.model.FrameRateOption
import com.vivek.screenrecorder.model.RecordingSettings
import com.vivek.screenrecorder.model.VideoQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<RecordingSettings> = _settings.asStateFlow()

    fun getCurrentSettings(): RecordingSettings = loadSettings()

    fun updateQuality(quality: VideoQuality) {
        update { it.copy(quality = quality) }
    }

    fun updateFrameRate(frameRate: FrameRateOption) {
        update { it.copy(frameRate = frameRate) }
    }

    fun updateBitrate(bitrate: BitrateOption) {
        update { it.copy(bitrate = bitrate) }
    }

    fun updateAudioSource(audioSource: AudioSourceOption) {
        update { it.copy(audioSource = audioSource) }
    }

    fun updateCountdown(countdown: CountdownOption) {
        update { it.copy(countdown = countdown) }
    }

    fun updateFloatingControls(enabled: Boolean) {
        update { it.copy(floatingControlsEnabled = enabled) }
    }

    fun updateSilenceIncomingNotifications(enabled: Boolean) {
        update { it.copy(silenceIncomingNotifications = enabled) }
    }

    fun updateHideRecordingNotification(enabled: Boolean) {
        update { it.copy(hideRecordingNotification = enabled) }
    }

    private inline fun update(transform: (RecordingSettings) -> RecordingSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        saveSettings(next)
    }

    private fun loadSettings(): RecordingSettings {
        return RecordingSettings(
            quality = enumValueOrDefault(prefs.getString(KEY_QUALITY, null), VideoQuality.P1080),
            frameRate = enumValueOrDefault(prefs.getString(KEY_FPS, null), FrameRateOption.FPS_30),
            bitrate = enumValueOrDefault(prefs.getString(KEY_BITRATE, null), BitrateOption.MEDIUM_8M),
            audioSource = enumValueOrDefault(prefs.getString(KEY_AUDIO, null), AudioSourceOption.INTERNAL),
            countdown = enumValueOrDefault(prefs.getString(KEY_COUNTDOWN, null), CountdownOption.SEC_3),
            floatingControlsEnabled = prefs.getBoolean(KEY_FLOATING, true),
            silenceIncomingNotifications = prefs.getBoolean(KEY_SILENCE_NOTIFICATIONS, false),
            hideRecordingNotification = prefs.getBoolean(KEY_HIDE_NOTIFICATION, false),
        )
    }

    private fun saveSettings(settings: RecordingSettings) {
        prefs.edit()
            .putString(KEY_QUALITY, settings.quality.name)
            .putString(KEY_FPS, settings.frameRate.name)
            .putString(KEY_BITRATE, settings.bitrate.name)
            .putString(KEY_AUDIO, settings.audioSource.name)
            .putString(KEY_COUNTDOWN, settings.countdown.name)
            .putBoolean(KEY_FLOATING, settings.floatingControlsEnabled)
            .putBoolean(KEY_SILENCE_NOTIFICATIONS, settings.silenceIncomingNotifications)
            .putBoolean(KEY_HIDE_NOTIFICATION, settings.hideRecordingNotification)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(name: String?, default: T): T {
        if (name == null) return default
        return runCatching { enumValueOf<T>(name) }.getOrDefault(default)
    }

    companion object {
        private const val PREFS_NAME = "screen_recorder_settings"
        private const val KEY_QUALITY = "quality"
        private const val KEY_FPS = "fps"
        private const val KEY_BITRATE = "bitrate"
        private const val KEY_AUDIO = "audio"
        private const val KEY_COUNTDOWN = "countdown"
        private const val KEY_FLOATING = "floating"
        private const val KEY_SILENCE_NOTIFICATIONS = "silence_notifications"
        private const val KEY_HIDE_NOTIFICATION = "hide_notification"
    }
}
