package com.vivek.screenrecorder.recorder

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import com.vivek.screenrecorder.MainActivity
import com.vivek.screenrecorder.R
import com.vivek.screenrecorder.data.RecordingsRepository
import com.vivek.screenrecorder.data.SettingsRepository
import com.vivek.screenrecorder.model.AudioSourceOption
import com.vivek.screenrecorder.model.RecordingSettings
import com.vivek.screenrecorder.model.RecordingStatus
import com.vivek.screenrecorder.model.VideoQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class ScreenRecordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var notificationManager: NotificationManager
    private lateinit var recordingsRepository: RecordingsRepository
    private lateinit var settingsRepository: SettingsRepository

    private var mediaProjection: MediaProjection? = null
    private var encoder: ScreenCaptureEncoder? = null
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null

    private var overlayController: FloatingOverlayController? = null
    private var countdownJob: Job? = null
    private var tickerJob: Job? = null

    private var activeAccumulatedMs = 0L
    private var activeSegmentStartMs = 0L
    private var isPaused = false
    private var isStopping = false
    private var hideAppNotification = false
    private var previousInterruptionFilter: Int? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (!isStopping) {
                stopRecordingAndFinish(cancelledDuringCountdown = countdownJob?.isActive == true)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        recordingsRepository = RecordingsRepository(this)
        settingsRepository = SettingsRepository(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = extractParcelableIntent(intent)
                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    beginSession(resultCode, resultData)
                } else {
                    RecordingStateHolder.setError("Screen capture permission was not granted.")
                    stopSelf()
                }
            }

            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_STOP -> stopRecordingAndFinish(cancelledDuringCountdown = countdownJob?.isActive == true)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        countdownJob?.cancel()
        overlayController?.hide()
        restoreDoNotDisturb()
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        runCatching { outputPfd?.close() }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun extractParcelableIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
    }

    private fun beginSession(resultCode: Int, resultData: Intent) {
        if (encoder != null || countdownJob?.isActive == true) return
        isStopping = false
        isPaused = false
        activeAccumulatedMs = 0L

        val settings = settingsRepository.getCurrentSettings()
        hideAppNotification = settings.hideRecordingNotification
        val hasAudioPermission = checkSelfPermission(
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var fgType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (settings.audioSource.requiresRecordAudio && hasAudioPermission) {
            fgType = fgType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }

        val initialStatus = if (settings.countdown.seconds > 0) {
            RecordingStatus.Countdown(settings.countdown.seconds)
        } else {
            RecordingStatus.Recording
        }

        enableDoNotDisturbIfAllowed(settings)

        startForeground(
            NOTIFICATION_ID,
            buildNotification(initialStatus, 0L),
            fgType
        )

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        val projection = runCatching {
            projectionManager.getMediaProjection(resultCode, resultData)
        }.getOrNull()

        if (projection == null) {
            RecordingStateHolder.setError("Failed to start MediaProjection session.")
            stopForegroundAndSelf()
            return
        }

        projection.registerCallback(projectionCallback, mainHandler)
        mediaProjection = projection

        if (settings.floatingControlsEnabled && Settings.canDrawOverlays(this)) {
            overlayController = FloatingOverlayController(
                context = this,
                onPauseResumeClick = {
                    if (isPaused) resumeRecording() else pauseRecording()
                },
                onStopClick = {
                    stopRecordingAndFinish(cancelledDuringCountdown = countdownJob?.isActive == true)
                }
            ).also { it.show() }
        }

        if (settings.countdown.seconds > 0) {
            countdownJob = serviceScope.launch {
                for (sec in settings.countdown.seconds downTo 1) {
                    val status = RecordingStatus.Countdown(sec)
                    RecordingStateHolder.setCountdown(sec)
                    updateNotification(status, 0L)
                    overlayController?.updateState(status, 0L)
                    delay(1000L)
                }
                startActualCapture(projection, settings, hasAudioPermission)
            }
        } else {
            startActualCapture(projection, settings, hasAudioPermission)
        }
    }

    private fun startActualCapture(
        projection: MediaProjection,
        settings: RecordingSettings,
        hasAudioPermission: Boolean,
    ) {
        val pending = recordingsRepository.createPendingVideoUri()
        if (pending == null) {
            RecordingStateHolder.setError("Could not create video file in MediaStore.")
            stopRecordingAndFinish(cancelledDuringCountdown = true)
            return
        }

        val (uri, _) = pending
        val pfd = runCatching { contentResolver.openFileDescriptor(uri, "rw") }.getOrNull()
        if (pfd == null) {
            recordingsRepository.discardPendingVideo(uri)
            RecordingStateHolder.setError("Unable to open output video file.")
            stopRecordingAndFinish(cancelledDuringCountdown = true)
            return
        }

        outputUri = uri
        outputPfd = pfd

        val (targetWidth, targetHeight, densityDpi) = resolveVideoDimensions(settings.quality)
        val effectiveAudio = if (settings.audioSource.requiresRecordAudio && !hasAudioPermission) {
            AudioSourceOption.NONE
        } else {
            settings.audioSource
        }

        val captureEncoder = ScreenCaptureEncoder(
            mediaProjection = projection,
            fileDescriptor = pfd.fileDescriptor,
            width = targetWidth,
            height = targetHeight,
            densityDpi = densityDpi,
            fps = settings.frameRate.fps,
            videoBitrate = settings.bitrate.bps,
            audioSource = effectiveAudio,
            onEncoderError = { message ->
                mainHandler.post {
                    RecordingStateHolder.setError(message)
                    stopRecordingAndFinish(cancelledDuringCountdown = false)
                }
            }
        )

        try {
            captureEncoder.start()
        } catch (e: Exception) {
            runCatching { pfd.close() }
            recordingsRepository.discardPendingVideo(uri)
            outputPfd = null
            outputUri = null
            RecordingStateHolder.setError("Encoder failed to start: ${e.localizedMessage ?: "unknown"}")
            stopRecordingAndFinish(cancelledDuringCountdown = true)
            return
        }

        encoder = captureEncoder
        isPaused = false
        activeAccumulatedMs = 0L
        activeSegmentStartMs = System.currentTimeMillis()

        RecordingStateHolder.setRecording(0L)
        updateNotification(RecordingStatus.Recording, 0L)
        overlayController?.updateState(RecordingStatus.Recording, 0L)
        startElapsedTicker()
    }

    private fun pauseRecording() {
        val currentEncoder = encoder ?: return
        if (isPaused || isStopping) return

        isPaused = true
        activeAccumulatedMs += (System.currentTimeMillis() - activeSegmentStartMs).coerceAtLeast(0L)
        currentEncoder.pause()

        RecordingStateHolder.setPaused(activeAccumulatedMs)
        updateNotification(RecordingStatus.Paused, activeAccumulatedMs)
        overlayController?.updateState(RecordingStatus.Paused, activeAccumulatedMs)
    }

    private fun resumeRecording() {
        val currentEncoder = encoder ?: return
        if (!isPaused || isStopping) return

        isPaused = false
        activeSegmentStartMs = System.currentTimeMillis()
        currentEncoder.resume()

        RecordingStateHolder.setRecording(activeAccumulatedMs)
        updateNotification(RecordingStatus.Recording, activeAccumulatedMs)
        overlayController?.updateState(RecordingStatus.Recording, activeAccumulatedMs)
    }

    private fun stopRecordingAndFinish(cancelledDuringCountdown: Boolean) {
        if (isStopping) return
        isStopping = true

        countdownJob?.cancel()
        countdownJob = null
        tickerJob?.cancel()
        tickerJob = null

        val activeEncoder = encoder
        encoder = null

        val finalDurationMs = if (activeEncoder != null) {
            if (isPaused) activeAccumulatedMs
            else activeAccumulatedMs + (System.currentTimeMillis() - activeSegmentStartMs).coerceAtLeast(0L)
        } else {
            0L
        }

        if (cancelledDuringCountdown || activeEncoder == null) {
            outputUri?.let { recordingsRepository.discardPendingVideo(it) }
            runCatching { outputPfd?.close() }
            outputUri = null
            outputPfd = null
            overlayController?.hide()
            restoreDoNotDisturb()
            runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
            runCatching { mediaProjection?.stop() }
            mediaProjection = null
            RecordingStateHolder.setIdle(savedUri = null)
            stopForegroundAndSelf()
            return
        }

        RecordingStateHolder.setSaving()
        updateNotification(RecordingStatus.Saving, finalDurationMs)
        overlayController?.updateState(RecordingStatus.Saving, finalDurationMs)

        serviceScope.launch {
            val savedUri = withContext(Dispatchers.IO) {
                val hasData = runCatching { activeEncoder.stop() }.getOrDefault(false)
                runCatching { outputPfd?.close() }
                outputPfd = null

                val uri = outputUri
                outputUri = null

                if (uri != null) {
                    if (hasData) {
                        recordingsRepository.finalizePendingVideo(uri, finalDurationMs)
                        uri
                    } else {
                        recordingsRepository.discardPendingVideo(uri)
                        null
                    }
                } else {
                    null
                }
            }

            overlayController?.hide()
            restoreDoNotDisturb()
            runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
            runCatching { mediaProjection?.stop() }
            mediaProjection = null

            RecordingStateHolder.setIdle(savedUri = savedUri)
            stopForegroundAndSelf()
        }
    }

    private fun startElapsedTicker() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            while (isActive && !isStopping) {
                delay(1000L)
                if (!isPaused && !isStopping) {
                    val elapsed = activeAccumulatedMs + (System.currentTimeMillis() - activeSegmentStartMs).coerceAtLeast(0L)
                    RecordingStateHolder.updateElapsed(elapsed)
                    overlayController?.updateState(RecordingStatus.Recording, elapsed)
                }
            }
        }
    }

    private fun resolveVideoDimensions(quality: VideoQuality): Triple<Int, Int, Int> {
        val windowManager = getSystemService(WindowManager::class.java)
        val rawWidth: Int
        val rawHeight: Int

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            rawWidth = bounds.width()
            rawHeight = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            rawWidth = metrics.widthPixels
            rawHeight = metrics.heightPixels
        }

        val densityDpi = resources.configuration.densityDpi
        val targetShort = quality.targetShortSide
        if (targetShort == null) {
            return Triple(alignTo16(rawWidth), alignTo16(rawHeight), densityDpi)
        }

        val currentShort = minOf(rawWidth, rawHeight)
        if (currentShort <= targetShort) {
            return Triple(alignTo16(rawWidth), alignTo16(rawHeight), densityDpi)
        }

        val scale = targetShort.toFloat() / currentShort.toFloat()
        val scaledWidth = alignTo16((rawWidth * scale).toInt())
        val scaledHeight = alignTo16((rawHeight * scale).toInt())
        val scaledDensity = (densityDpi * scale).toInt().coerceAtLeast(120)
        return Triple(scaledWidth, scaledHeight, scaledDensity)
    }

    private fun alignTo16(value: Int): Int {
        val aligned = ((value + 8) / 16) * 16
        return aligned.coerceAtLeast(160)
    }

    private fun stopForegroundAndSelf() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun enableDoNotDisturbIfAllowed(settings: RecordingSettings) {
        if (!settings.silenceIncomingNotifications || !notificationManager.isNotificationPolicyAccessGranted) {
            return
        }
        runCatching {
            if (previousInterruptionFilter == null) {
                previousInterruptionFilter = notificationManager.currentInterruptionFilter
            }
            if (notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_NONE) {
                notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
            }
        }
    }

    private fun restoreDoNotDisturb() {
        val prev = previousInterruptionFilter ?: return
        previousInterruptionFilter = null
        if (!notificationManager.isNotificationPolicyAccessGranted) return
        runCatching {
            notificationManager.setInterruptionFilter(prev)
        }
    }

    private fun createNotificationChannel() {
        val standardChannel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        val minimalChannel = NotificationChannel(
            CHANNEL_ID_MINIMAL,
            getString(R.string.notification_channel_minimal_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = getString(R.string.notification_channel_minimal_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        notificationManager.createNotificationChannels(listOf(standardChannel, minimalChannel))
    }

    private fun updateNotification(status: RecordingStatus, elapsedMs: Long) {
        if (hideAppNotification) return
        notificationManager.notify(NOTIFICATION_ID, buildNotification(status, elapsedMs))
    }

    private fun buildNotification(status: RecordingStatus, elapsedMs: Long): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (hideAppNotification) {
            val minimalBuilder = Notification.Builder(this, CHANNEL_ID_MINIMAL)
                .setSmallIcon(R.drawable.ic_notif_record)
                .setContentIntent(openAppIntent)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("Recording session active")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                minimalBuilder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
            }
            return minimalBuilder.build()
        }

        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenRecordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title: String
        val content: String

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_record)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }

        when (status) {
            is RecordingStatus.Countdown -> {
                title = "Starting Screen Recording"
                content = "Recording starts in ${status.remainingSeconds}s..."
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_overlay_stop),
                        "Cancel",
                        stopPendingIntent
                    ).build()
                )
            }

            RecordingStatus.Recording -> {
                title = "Recording Screen"
                content = "Recording in progress"
                builder.setUsesChronometer(true)
                builder.setWhen(System.currentTimeMillis() - elapsedMs)
                val pauseIntent = PendingIntent.getService(
                    this,
                    2,
                    Intent(this, ScreenRecordService::class.java).apply { action = ACTION_PAUSE },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_overlay_pause),
                        "Pause",
                        pauseIntent
                    ).build()
                )
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_overlay_stop),
                        "Stop",
                        stopPendingIntent
                    ).build()
                )
            }

            RecordingStatus.Paused -> {
                title = "Recording Paused"
                content = "Paused at ${formatDuration(elapsedMs)}"
                builder.setUsesChronometer(false)
                val resumeIntent = PendingIntent.getService(
                    this,
                    3,
                    Intent(this, ScreenRecordService::class.java).apply { action = ACTION_RESUME },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_overlay_play),
                        "Resume",
                        resumeIntent
                    ).build()
                )
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_overlay_stop),
                        "Stop",
                        stopPendingIntent
                    ).build()
                )
            }

            RecordingStatus.Saving -> {
                title = "Saving Recording"
                content = "Finalizing video file..."
                builder.setUsesChronometer(false)
            }

            else -> {
                title = getString(R.string.app_name)
                content = "Active"
            }
        }

        return builder
            .setContentTitle(title)
            .setContentText(content)
            .build()
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    companion object {
        private const val CHANNEL_ID = "screen_recorder_channel"
        private const val CHANNEL_ID_MINIMAL = "screen_recorder_silent_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.vivek.screenrecorder.ACTION_START"
        const val ACTION_PAUSE = "com.vivek.screenrecorder.ACTION_PAUSE"
        const val ACTION_RESUME = "com.vivek.screenrecorder.ACTION_RESUME"
        const val ACTION_STOP = "com.vivek.screenrecorder.ACTION_STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun createStartIntent(context: Context, resultCode: Int, data: Intent): Intent {
            return Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, ScreenRecordService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }
}
