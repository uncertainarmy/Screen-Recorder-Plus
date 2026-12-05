package com.vivek.screenrecorder.recorder

import android.net.Uri
import com.vivek.screenrecorder.model.RecordingStateSnapshot
import com.vivek.screenrecorder.model.RecordingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object RecordingStateHolder {
    private val _state = MutableStateFlow(RecordingStateSnapshot())
    val state: StateFlow<RecordingStateSnapshot> = _state.asStateFlow()

    fun setCountdown(remainingSeconds: Int) {
        _state.update {
            it.copy(
                status = RecordingStatus.Countdown(remainingSeconds),
                elapsedMillis = 0L,
                lastError = null,
            )
        }
    }

    fun setRecording(elapsedMillis: Long = _state.value.elapsedMillis) {
        _state.update {
            it.copy(
                status = RecordingStatus.Recording,
                elapsedMillis = elapsedMillis,
                lastError = null,
            )
        }
    }

    fun setPaused(elapsedMillis: Long) {
        _state.update {
            it.copy(
                status = RecordingStatus.Paused,
                elapsedMillis = elapsedMillis,
            )
        }
    }

    fun updateElapsed(elapsedMillis: Long) {
        _state.update {
            it.copy(elapsedMillis = elapsedMillis)
        }
    }

    fun setSaving() {
        _state.update {
            it.copy(status = RecordingStatus.Saving)
        }
    }

    fun setIdle(savedUri: Uri? = null) {
        _state.update {
            it.copy(
                status = RecordingStatus.Idle,
                elapsedMillis = 0L,
                lastSavedUri = savedUri ?: it.lastSavedUri,
                recordingsRefreshSignal = if (savedUri != null) it.recordingsRefreshSignal + 1 else it.recordingsRefreshSignal,
            )
        }
    }

    fun setError(message: String) {
        _state.update {
            it.copy(
                status = RecordingStatus.Error(message),
                elapsedMillis = 0L,
                lastError = message,
            )
        }
    }

    fun clearError() {
        _state.update {
            val nextStatus = if (it.status is RecordingStatus.Error) RecordingStatus.Idle else it.status
            it.copy(status = nextStatus, lastError = null)
        }
    }
}
