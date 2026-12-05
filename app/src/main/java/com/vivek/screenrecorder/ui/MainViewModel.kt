package com.vivek.screenrecorder.ui

import android.app.Application
import android.content.IntentSender
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vivek.screenrecorder.data.DeleteResult
import com.vivek.screenrecorder.data.RecordingsRepository
import com.vivek.screenrecorder.data.SettingsRepository
import com.vivek.screenrecorder.model.AudioSourceOption
import com.vivek.screenrecorder.model.BitrateOption
import com.vivek.screenrecorder.model.CountdownOption
import com.vivek.screenrecorder.model.FrameRateOption
import com.vivek.screenrecorder.model.RecordedVideo
import com.vivek.screenrecorder.model.RecordingSettings
import com.vivek.screenrecorder.model.RecordingStateSnapshot
import com.vivek.screenrecorder.model.VideoQuality
import com.vivek.screenrecorder.recorder.RecordingStateHolder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application)
    private val recordingsRepository = RecordingsRepository(application)

    val settings: StateFlow<RecordingSettings> = settingsRepository.settings
    val recordingState: StateFlow<RecordingStateSnapshot> = RecordingStateHolder.state

    private val _recordings = MutableStateFlow<List<RecordedVideo>>(emptyList())
    val recordings: StateFlow<List<RecordedVideo>> = _recordings.asStateFlow()

    private val _isLoadingRecordings = MutableStateFlow(false)
    val isLoadingRecordings: StateFlow<Boolean> = _isLoadingRecordings.asStateFlow()

    private val _thumbnails = MutableStateFlow<Map<Long, Bitmap?>>(emptyMap())
    val thumbnails: StateFlow<Map<Long, Bitmap?>> = _thumbnails.asStateFlow()

    private val _deleteConfirmationSender = MutableSharedFlow<IntentSender>()
    val deleteConfirmationSender: SharedFlow<IntentSender> = _deleteConfirmationSender.asSharedFlow()

    private val _uiMessage = MutableSharedFlow<String>()
    val uiMessage: SharedFlow<String> = _uiMessage.asSharedFlow()

    init {
        refreshRecordings()
        viewModelScope.launch {
            RecordingStateHolder.state
                .map { it.recordingsRefreshSignal }
                .distinctUntilChanged()
                .collect { signal ->
                    if (signal > 0L) {
                        refreshRecordings()
                        _uiMessage.emit("Recording saved to Movies/ScreenRecorder")
                    }
                }
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            _isLoadingRecordings.value = true
            val items = recordingsRepository.getRecordings()
            _recordings.value = items
            _isLoadingRecordings.value = false
        }
    }

    fun loadThumbnailIfNeeded(video: RecordedVideo) {
        if (_thumbnails.value.containsKey(video.id)) return
        viewModelScope.launch {
            val bitmap = recordingsRepository.loadThumbnail(video.uri)
            _thumbnails.update { it + (video.id to bitmap) }
        }
    }

    fun renameVideo(video: RecordedVideo, newName: String) {
        viewModelScope.launch {
            val ok = recordingsRepository.renameVideo(video.uri, newName)
            if (ok) {
                refreshRecordings()
                _uiMessage.emit("Recording renamed")
            } else {
                _uiMessage.emit("Could not rename recording")
            }
        }
    }

    fun deleteVideo(video: RecordedVideo) {
        viewModelScope.launch {
            when (val result = recordingsRepository.deleteVideo(video.uri)) {
                DeleteResult.Success -> {
                    _thumbnails.update { it - video.id }
                    refreshRecordings()
                    _uiMessage.emit("Recording deleted")
                }

                is DeleteResult.RequiresConfirmation -> {
                    _deleteConfirmationSender.emit(result.intentSender)
                }

                is DeleteResult.Failure -> {
                    _uiMessage.emit(result.error)
                }
            }
        }
    }

    fun updateQuality(quality: VideoQuality) = settingsRepository.updateQuality(quality)
    fun updateFrameRate(frameRate: FrameRateOption) = settingsRepository.updateFrameRate(frameRate)
    fun updateBitrate(bitrate: BitrateOption) = settingsRepository.updateBitrate(bitrate)
    fun updateAudioSource(audioSource: AudioSourceOption) = settingsRepository.updateAudioSource(audioSource)
    fun updateCountdown(countdown: CountdownOption) = settingsRepository.updateCountdown(countdown)
    fun updateFloatingControls(enabled: Boolean) = settingsRepository.updateFloatingControls(enabled)
    fun updateSilenceIncomingNotifications(enabled: Boolean) =
        settingsRepository.updateSilenceIncomingNotifications(enabled)
    fun updateHideRecordingNotification(enabled: Boolean) =
        settingsRepository.updateHideRecordingNotification(enabled)
    fun clearError() = RecordingStateHolder.clearError()
}
