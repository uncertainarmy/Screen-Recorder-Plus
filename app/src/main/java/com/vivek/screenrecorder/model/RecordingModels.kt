package com.vivek.screenrecorder.model

import android.net.Uri

enum class AudioSourceOption(
    val label: String,
    val description: String,
    val requiresRecordAudio: Boolean,
) {
    NONE("No Audio", "Silent screen capture", false),
    MICROPHONE("Microphone", "Record your voice", true),
    INTERNAL("Internal Audio", "Record app & game audio", true),
    INTERNAL_AND_MIC("Internal + Mic", "Mix device audio and mic", true),
}

enum class VideoQuality(
    val label: String,
    val targetShortSide: Int?,
) {
    AUTO("Auto (Screen)", null),
    P1080("1080p Full HD", 1080),
    P720("720p HD", 720),
    P480("480p SD", 480),
}

enum class FrameRateOption(val label: String, val fps: Int) {
    FPS_24("24 FPS", 24),
    FPS_30("30 FPS", 30),
    FPS_60("60 FPS", 60),
}

enum class BitrateOption(val label: String, val bps: Int) {
    LOW_4M("4 Mbps", 4_000_000),
    MEDIUM_8M("8 Mbps", 8_000_000),
    HIGH_12M("12 Mbps", 12_000_000),
    ULTRA_16M("16 Mbps", 16_000_000),
}

enum class CountdownOption(val label: String, val seconds: Int) {
    OFF("Off", 0),
    SEC_3("3 sec", 3),
    SEC_5("5 sec", 5),
}

data class RecordingSettings(
    val quality: VideoQuality = VideoQuality.P1080,
    val frameRate: FrameRateOption = FrameRateOption.FPS_30,
    val bitrate: BitrateOption = BitrateOption.MEDIUM_8M,
    val audioSource: AudioSourceOption = AudioSourceOption.INTERNAL,
    val countdown: CountdownOption = CountdownOption.SEC_3,
    val floatingControlsEnabled: Boolean = true,
    val silenceIncomingNotifications: Boolean = false,
    val hideRecordingNotification: Boolean = false,
)

sealed interface RecordingStatus {
    data object Idle : RecordingStatus
    data class Countdown(val remainingSeconds: Int) : RecordingStatus
    data object Recording : RecordingStatus
    data object Paused : RecordingStatus
    data object Saving : RecordingStatus
    data class Error(val message: String) : RecordingStatus
}

data class RecordingStateSnapshot(
    val status: RecordingStatus = RecordingStatus.Idle,
    val elapsedMillis: Long = 0L,
    val lastSavedUri: Uri? = null,
    val lastError: String? = null,
    val recordingsRefreshSignal: Long = 0L,
)

data class RecordedVideo(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateAddedSec: Long,
)
