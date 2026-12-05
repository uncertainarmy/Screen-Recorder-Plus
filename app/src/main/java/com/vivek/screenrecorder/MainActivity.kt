package com.vivek.screenrecorder

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.net.toUri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.vivek.screenrecorder.recorder.ScreenRecordService
import com.vivek.screenrecorder.ui.MainViewModel
import com.vivek.screenrecorder.ui.ScreenRecorderApp
import com.vivek.screenrecorder.ui.theme.ScreenRecorderTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var hasAudioPermissionState by mutableStateOf(false)
    private var hasOverlayPermissionState by mutableStateOf(false)
    private var hasNotificationPermissionState by mutableStateOf(true)
    private var hasDndAccessState by mutableStateOf(false)
    private var pendingStartAfterPermission = false

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            val serviceIntent = ScreenRecordService.createStartIntent(
                context = this,
                resultCode = result.resultCode,
                data = data
            )
            startForegroundService(serviceIntent)
        }
    }

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissionFlags()
        val settings = viewModel.settings.value
        val audioOk = !settings.audioSource.requiresRecordAudio || hasAudioPermissionState
        if (pendingStartAfterPermission) {
            pendingStartAfterPermission = false
            if (audioOk) {
                launchScreenCapturePrompt()
            }
        }
    }

    private val overlaySettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshPermissionFlags()
    }

    private val dndSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshPermissionFlags()
    }

    private val deleteConfirmLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            viewModel.refreshRecordings()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
            }
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshPermissionFlags()

        setContent {
            val recordingState by viewModel.recordingState.collectAsState()
            val settings by viewModel.settings.collectAsState()
            val recordings by viewModel.recordings.collectAsState()
            val isLoadingRecordings by viewModel.isLoadingRecordings.collectAsState()
            val thumbnails by viewModel.thumbnails.collectAsState()

            val snackbarHostState = remember { SnackbarHostState() }
            val coroutineScope = rememberCoroutineScope()

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                refreshPermissionFlags()
                viewModel.refreshRecordings()
            }

            LaunchedEffect(Unit) {
                viewModel.uiMessage.collect { message ->
                    snackbarHostState.showSnackbar(message)
                }
            }

            LaunchedEffect(Unit) {
                viewModel.deleteConfirmationSender.collect { sender ->
                    deleteConfirmLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }
            }

            ScreenRecorderTheme {
                ScreenRecorderApp(
                    recordingState = recordingState,
                    settings = settings,
                    recordings = recordings,
                    isLoadingRecordings = isLoadingRecordings,
                    thumbnails = thumbnails,
                    hasAudioPermission = hasAudioPermissionState,
                    hasOverlayPermission = hasOverlayPermissionState,
                    hasNotificationPermission = hasNotificationPermissionState,
                    hasDndAccess = hasDndAccessState,
                    snackbarHostState = snackbarHostState,
                    onStartClick = { handleStartRecordingRequested() },
                    onPauseClick = {
                        ScreenRecordService.sendAction(this, ScreenRecordService.ACTION_PAUSE)
                    },
                    onResumeClick = {
                        ScreenRecordService.sendAction(this, ScreenRecordService.ACTION_RESUME)
                    },
                    onStopClick = {
                        ScreenRecordService.sendAction(this, ScreenRecordService.ACTION_STOP)
                    },
                    onDismissError = { viewModel.clearError() },
                    onRequestAudioPermission = {
                        permissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionsLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                    },
                    onOpenOverlaySettings = { openOverlayPermissionSettings() },
                    onOpenDndSettings = { openDndPermissionSettings() },
                    onUpdateQuality = viewModel::updateQuality,
                    onUpdateFrameRate = viewModel::updateFrameRate,
                    onUpdateBitrate = viewModel::updateBitrate,
                    onUpdateAudioSource = viewModel::updateAudioSource,
                    onUpdateCountdown = viewModel::updateCountdown,
                    onUpdateFloatingControls = viewModel::updateFloatingControls,
                    onUpdateSilenceIncomingNotifications = viewModel::updateSilenceIncomingNotifications,
                    onUpdateHideRecordingNotification = viewModel::updateHideRecordingNotification,
                    onRefreshRecordings = viewModel::refreshRecordings,
                    onLoadThumbnail = viewModel::loadThumbnailIfNeeded,
                    onShareVideo = { video ->
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "video/mp4"
                            putExtra(Intent.EXTRA_STREAM, video.uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching {
                            startActivity(Intent.createChooser(shareIntent, "Share recording"))
                        }.onFailure {
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar("No app available to share video")
                            }
                        }
                    },
                    onRenameVideo = viewModel::renameVideo,
                    onDeleteVideo = viewModel::deleteVideo,
                )
            }
        }
    }

    private fun handleStartRecordingRequested() {
        refreshPermissionFlags()
        val settings = viewModel.settings.value
        val needed = mutableListOf<String>()

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotificationPermissionState &&
            !settings.hideRecordingNotification
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (settings.audioSource.requiresRecordAudio && !hasAudioPermissionState) {
            needed += Manifest.permission.RECORD_AUDIO
        }

        if (needed.isNotEmpty()) {
            pendingStartAfterPermission = true
            permissionsLauncher.launch(needed.toTypedArray())
            return
        }

        launchScreenCapturePrompt()
    }

    private fun launchScreenCapturePrompt() {
        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            projectionManager.createScreenCaptureIntent(
                MediaProjectionConfig.createConfigForDefaultDisplay()
            )
        } else {
            projectionManager.createScreenCaptureIntent()
        }
        mediaProjectionLauncher.launch(captureIntent)
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:$packageName".toUri()
        )
        overlaySettingsLauncher.launch(intent)
    }

    private fun openDndPermissionSettings() {
        runCatching {
            dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }

    private fun refreshPermissionFlags() {
        hasAudioPermissionState = checkSelfPermission(
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        hasOverlayPermissionState = Settings.canDrawOverlays(this)

        hasNotificationPermissionState = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        val notificationManager = getSystemService(NotificationManager::class.java)
        hasDndAccessState = notificationManager.isNotificationPolicyAccessGranted
    }
}
