package com.vivek.screenrecorder.ui

import android.graphics.Bitmap
import android.text.format.Formatter
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vivek.screenrecorder.model.AudioSourceOption
import com.vivek.screenrecorder.model.BitrateOption
import com.vivek.screenrecorder.model.CountdownOption
import com.vivek.screenrecorder.model.FrameRateOption
import com.vivek.screenrecorder.model.RecordedVideo
import com.vivek.screenrecorder.model.RecordingSettings
import com.vivek.screenrecorder.model.RecordingStateSnapshot
import com.vivek.screenrecorder.model.RecordingStatus
import com.vivek.screenrecorder.model.VideoQuality
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AppTab(val label: String, val icon: ImageVector) {
    RECORD("Record", Icons.Rounded.Videocam),
    RECORDINGS("Recordings", Icons.Rounded.VideoLibrary),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenRecorderApp(
    recordingState: RecordingStateSnapshot,
    settings: RecordingSettings,
    recordings: List<RecordedVideo>,
    isLoadingRecordings: Boolean,
    thumbnails: Map<Long, Bitmap?>,
    hasAudioPermission: Boolean,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasDndAccess: Boolean,
    snackbarHostState: SnackbarHostState,
    onStartClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onStopClick: () -> Unit,
    onDismissError: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onUpdateQuality: (VideoQuality) -> Unit,
    onUpdateFrameRate: (FrameRateOption) -> Unit,
    onUpdateBitrate: (BitrateOption) -> Unit,
    onUpdateAudioSource: (AudioSourceOption) -> Unit,
    onUpdateCountdown: (CountdownOption) -> Unit,
    onUpdateFloatingControls: (Boolean) -> Unit,
    onUpdateSilenceIncomingNotifications: (Boolean) -> Unit,
    onUpdateHideRecordingNotification: (Boolean) -> Unit,
    onRefreshRecordings: () -> Unit,
    onLoadThumbnail: (RecordedVideo) -> Unit,
    onShareVideo: (RecordedVideo) -> Unit,
    onRenameVideo: (RecordedVideo, String) -> Unit,
    onDeleteVideo: (RecordedVideo) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.RECORD) }
    var playingVideo by remember { mutableStateOf<RecordedVideo?>(null) }
    var renamingVideo by remember { mutableStateOf<RecordedVideo?>(null) }
    var deletingVideo by remember { mutableStateOf<RecordedVideo?>(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.FiberManualRecord,
                            contentDescription = null,
                            tint = if (recordingState.status is RecordingStatus.Recording) {
                                Color(0xFFE53935)
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when (selectedTab) {
                                AppTab.RECORD -> "Screen Record+"
                                AppTab.RECORDINGS -> "Recordings (${recordings.size})"
                                AppTab.SETTINGS -> "Recording Settings"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                actions = {
                    if (selectedTab == AppTab.RECORDINGS) {
                        IconButton(onClick = onRefreshRecordings) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh recordings")
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                AppTab.RECORD -> RecordTab(
                    recordingState = recordingState,
                    settings = settings,
                    hasAudioPermission = hasAudioPermission,
                    hasOverlayPermission = hasOverlayPermission,
                    hasNotificationPermission = hasNotificationPermission,
                    hasDndAccess = hasDndAccess,
                    onStartClick = onStartClick,
                    onPauseClick = onPauseClick,
                    onResumeClick = onResumeClick,
                    onStopClick = onStopClick,
                    onDismissError = onDismissError,
                    onRequestAudioPermission = onRequestAudioPermission,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                    onOpenDndSettings = onOpenDndSettings,
                    onUpdateAudioSource = onUpdateAudioSource,
                    onUpdateCountdown = onUpdateCountdown,
                    onUpdateFloatingControls = onUpdateFloatingControls,
                    onUpdateSilenceIncomingNotifications = onUpdateSilenceIncomingNotifications,
                    onUpdateHideRecordingNotification = onUpdateHideRecordingNotification,
                    onOpenRecordings = { selectedTab = AppTab.RECORDINGS },
                )

                AppTab.RECORDINGS -> RecordingsTab(
                    recordings = recordings,
                    isLoading = isLoadingRecordings,
                    thumbnails = thumbnails,
                    onLoadThumbnail = onLoadThumbnail,
                    onPlay = { playingVideo = it },
                    onShare = onShareVideo,
                    onRename = { renamingVideo = it },
                    onDelete = { deletingVideo = it },
                )

                AppTab.SETTINGS -> SettingsTab(
                    settings = settings,
                    isSessionActive = recordingState.status.isSessionActive(),
                    hasOverlayPermission = hasOverlayPermission,
                    hasAudioPermission = hasAudioPermission,
                    hasDndAccess = hasDndAccess,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                    onOpenDndSettings = onOpenDndSettings,
                    onRequestAudioPermission = onRequestAudioPermission,
                    onUpdateQuality = onUpdateQuality,
                    onUpdateFrameRate = onUpdateFrameRate,
                    onUpdateBitrate = onUpdateBitrate,
                    onUpdateAudioSource = onUpdateAudioSource,
                    onUpdateCountdown = onUpdateCountdown,
                    onUpdateFloatingControls = onUpdateFloatingControls,
                    onUpdateSilenceIncomingNotifications = onUpdateSilenceIncomingNotifications,
                    onUpdateHideRecordingNotification = onUpdateHideRecordingNotification,
                )
            }
        }
    }

    playingVideo?.let { video ->
        VideoPlayerDialog(
            video = video,
            onDismiss = { playingVideo = null }
        )
    }

    renamingVideo?.let { video ->
        RenameVideoDialog(
            video = video,
            onDismiss = { renamingVideo = null },
            onConfirm = { newName ->
                onRenameVideo(video, newName)
                renamingVideo = null
            }
        )
    }

    deletingVideo?.let { video ->
        AlertDialog(
            onDismissRequest = { deletingVideo = null },
            title = { Text("Delete Recording?") },
            text = { Text("This will permanently remove \"${video.displayName}\" from your device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteVideo(video)
                        deletingVideo = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingVideo = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun RecordTab(
    recordingState: RecordingStateSnapshot,
    settings: RecordingSettings,
    hasAudioPermission: Boolean,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasDndAccess: Boolean,
    onStartClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onStopClick: () -> Unit,
    onDismissError: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onUpdateAudioSource: (AudioSourceOption) -> Unit,
    onUpdateCountdown: (CountdownOption) -> Unit,
    onUpdateFloatingControls: (Boolean) -> Unit,
    onUpdateSilenceIncomingNotifications: (Boolean) -> Unit,
    onUpdateHideRecordingNotification: (Boolean) -> Unit,
    onOpenRecordings: () -> Unit,
) {
    val status = recordingState.status
    val isSessionActive = status.isSessionActive()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (status is RecordingStatus.Error) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = status.message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismissError) {
                        Text("Dismiss")
                    }
                }
            }
        }

        HeroRecorderCard(
            status = status,
            elapsedMillis = recordingState.elapsedMillis,
            settings = settings,
            onStartClick = onStartClick,
            onPauseClick = onPauseClick,
            onResumeClick = onResumeClick,
            onStopClick = onStopClick,
        )

        if (!hasNotificationPermission && !settings.hideRecordingNotification) {
            PermissionBanner(
                title = "Notification Permission Needed",
                subtitle = "Enable notifications so you can pause or stop recordings from the status bar.",
                actionLabel = "Grant",
                onAction = onRequestNotificationPermission,
            )
        }

        if (settings.silenceIncomingNotifications && !hasDndAccess) {
            PermissionBanner(
                title = "Do Not Disturb Access Needed",
                subtitle = "Allow Do Not Disturb access to silence incoming notifications while recording.",
                actionLabel = "Enable",
                onAction = onOpenDndSettings,
            )
        }

        if (settings.audioSource.requiresRecordAudio && !hasAudioPermission) {
            PermissionBanner(
                title = "Microphone Permission Required",
                subtitle = "${settings.audioSource.label} requires Record Audio permission.",
                actionLabel = "Allow Audio",
                onAction = onRequestAudioPermission,
            )
        }

        if (settings.floatingControlsEnabled && !hasOverlayPermission) {
            PermissionBanner(
                title = "Floating Controls Permission",
                subtitle = "Allow \"Display over other apps\" to show the draggable Pause/Stop bubble.",
                actionLabel = "Enable",
                onAction = onOpenOverlaySettings,
            )
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Quick Controls",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Audio Source",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AudioSourceOption.entries.forEach { option ->
                            FilterChip(
                                selected = settings.audioSource == option,
                                enabled = !isSessionActive,
                                onClick = { onUpdateAudioSource(option) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (option) {
                                            AudioSourceOption.NONE -> Icons.AutoMirrored.Rounded.VolumeOff
                                            AudioSourceOption.MICROPHONE -> Icons.Rounded.Mic
                                            AudioSourceOption.INTERNAL -> Icons.AutoMirrored.Rounded.VolumeUp
                                            AudioSourceOption.INTERNAL_AND_MIC -> Icons.Rounded.GraphicEq
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = { Text(option.label) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Countdown Timer",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CountdownOption.entries.forEach { option ->
                            FilterChip(
                                selected = settings.countdown == option,
                                enabled = !isSessionActive,
                                onClick = { onUpdateCountdown(option) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Timer,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = { Text(option.label) }
                            )
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Floating Bubble Controls",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (hasOverlayPermission) {
                                "Draggable Pause & Stop widget while recording"
                            } else {
                                "Requires Display over other apps permission"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.floatingControlsEnabled,
                        enabled = !isSessionActive,
                        onCheckedChange = { checked ->
                            onUpdateFloatingControls(checked)
                            if (checked && !hasOverlayPermission) {
                                onOpenOverlaySettings()
                            }
                        }
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DoNotDisturbOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Silence Notifications (DND)",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (hasDndAccess) {
                                "Blocks incoming pop-up notifications while recording"
                            } else {
                                "Requires Do Not Disturb access permission"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.silenceIncomingNotifications,
                        enabled = !isSessionActive,
                        onCheckedChange = { checked ->
                            onUpdateSilenceIncomingNotifications(checked)
                            if (checked && !hasDndAccess) {
                                onOpenDndSettings()
                            }
                        }
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Hide App Notification",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Minimizes this app's status bar notification during recording",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.hideRecordingNotification,
                        enabled = !isSessionActive,
                        onCheckedChange = onUpdateHideRecordingNotification
                    )
                }
            }
        }

        if ((recordingState.lastSavedUri != null) && (status is RecordingStatus.Idle)) {
            OutlinedButton(
                onClick = onOpenRecordings,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.VideoLibrary, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("View Saved Recordings")
            }
        }
    }
}

@Composable
private fun HeroRecorderCard(
    status: RecordingStatus,
    elapsedMillis: Long,
    settings: RecordingSettings,
    onStartClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onStopClick: () -> Unit,
) {
    val containerColor by animateColorAsState(
        targetValue = when (status) {
            RecordingStatus.Recording -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
            RecordingStatus.Paused -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
            is RecordingStatus.Countdown -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "heroContainerColor"
    )

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dotColor = when (status) {
                        RecordingStatus.Recording -> Color(0xFFE53935)
                        RecordingStatus.Paused -> Color(0xFFFB8C00)
                        is RecordingStatus.Countdown -> MaterialTheme.colorScheme.primary
                        RecordingStatus.Saving -> Color(0xFF43A047)
                        else -> MaterialTheme.colorScheme.outline
                    }
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when (status) {
                            RecordingStatus.Idle, is RecordingStatus.Error -> "Ready to Record"
                            is RecordingStatus.Countdown -> "Starting in ${status.remainingSeconds}s"
                            RecordingStatus.Recording -> "Recording in Progress"
                            RecordingStatus.Paused -> "Recording Paused"
                            RecordingStatus.Saving -> "Finalizing Video..."
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            when (status) {
                is RecordingStatus.Countdown -> {
                    Text(
                        text = status.remainingSeconds.toString(),
                        style = MaterialTheme.typography.displayLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                RecordingStatus.Saving -> {
                    CircularProgressIndicator(modifier = Modifier.size(48.dp))
                }

                else -> {
                    Text(
                        text = formatDuration(elapsedMillis),
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            Text(
                text = "${settings.quality.label} • ${settings.frameRate.label} • ${settings.bitrate.label} • ${settings.audioSource.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            when (status) {
                RecordingStatus.Idle, is RecordingStatus.Error -> {
                    Button(
                        onClick = onStartClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.FiberManualRecord, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start Recording", style = MaterialTheme.typography.titleMedium)
                    }
                }

                is RecordingStatus.Countdown -> {
                    OutlinedButton(
                        onClick = onStopClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Cancel Countdown")
                    }
                }

                RecordingStatus.Recording, RecordingStatus.Paused -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FilledTonalButton(
                            onClick = if (status == RecordingStatus.Paused) onResumeClick else onPauseClick,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(
                                imageVector = if (status == RecordingStatus.Paused) {
                                    Icons.Rounded.PlayArrow
                                } else {
                                    Icons.Rounded.Pause
                                },
                                contentDescription = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (status == RecordingStatus.Paused) "Resume" else "Pause")
                        }

                        Button(
                            onClick = onStopClick,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFD32F2F),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                    }
                }

                RecordingStatus.Saving -> Unit
            }
        }
    }
}

@Composable
private fun PermissionBanner(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun RecordingsTab(
    recordings: List<RecordedVideo>,
    isLoading: Boolean,
    thumbnails: Map<Long, Bitmap?>,
    onLoadThumbnail: (RecordedVideo) -> Unit,
    onPlay: (RecordedVideo) -> Unit,
    onShare: (RecordedVideo) -> Unit,
    onRename: (RecordedVideo) -> Unit,
    onDelete: (RecordedVideo) -> Unit,
) {
    if (isLoading && recordings.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (recordings.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VideoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.outline
                )
                Text(
                    text = "No Recordings Yet",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Videos you record will appear here and in Movies/ScreenRecorder.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(recordings, key = { it.id }) { video ->
            LaunchedEffect(video.id) {
                onLoadThumbnail(video)
            }
            RecordingItemCard(
                video = video,
                thumbnail = thumbnails[video.id],
                onPlay = { onPlay(video) },
                onShare = { onShare(video) },
                onRename = { onRename(video) },
                onDelete = { onDelete(video) },
            )
        }
    }
}

@Composable
private fun RecordingItemCard(
    video: RecordedVideo,
    thumbnail: Bitmap?,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val sizeText = remember(video.sizeBytes) {
        Formatter.formatShortFileSize(context, video.sizeBytes)
    }
    val dateText = remember(video.dateAddedSec) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(video.dateAddedSec * 1000L))
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onPlay)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .aspectRatio(16f / 10f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbnail != null) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = video.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline
                        )
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = CircleShape,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (video.durationMs > 0L) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                        ) {
                            Text(
                                text = formatDuration(video.durationMs),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = video.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val resolution = if (video.width > 0 && video.height > 0) {
                        "${video.width}×${video.height} • "
                    } else {
                        ""
                    }
                    Text(
                        text = "$resolution$sizeText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onPlay) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play")
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share")
                }
                IconButton(onClick = onRename) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Rename")
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: RecordingSettings,
    isSessionActive: Boolean,
    hasOverlayPermission: Boolean,
    hasAudioPermission: Boolean,
    hasDndAccess: Boolean,
    onOpenOverlaySettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onUpdateQuality: (VideoQuality) -> Unit,
    onUpdateFrameRate: (FrameRateOption) -> Unit,
    onUpdateBitrate: (BitrateOption) -> Unit,
    onUpdateAudioSource: (AudioSourceOption) -> Unit,
    onUpdateCountdown: (CountdownOption) -> Unit,
    onUpdateFloatingControls: (Boolean) -> Unit,
    onUpdateSilenceIncomingNotifications: (Boolean) -> Unit,
    onUpdateHideRecordingNotification: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (isSessionActive) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                )
            ) {
                Text(
                    text = "Stop the active recording to change quality or audio settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        SettingsSectionCard(title = "Video Quality") {
            Text("Resolution", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VideoQuality.entries.forEach { quality ->
                    FilterChip(
                        selected = settings.quality == quality,
                        enabled = !isSessionActive,
                        onClick = { onUpdateQuality(quality) },
                        label = { Text(quality.label) }
                    )
                }
            }

            Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FrameRateOption.entries.forEach { fps ->
                    FilterChip(
                        selected = settings.frameRate == fps,
                        enabled = !isSessionActive,
                        onClick = { onUpdateFrameRate(fps) },
                        label = { Text(fps.label) }
                    )
                }
            }

            Text("Bitrate", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BitrateOption.entries.forEach { bitrate ->
                    FilterChip(
                        selected = settings.bitrate == bitrate,
                        enabled = !isSessionActive,
                        onClick = { onUpdateBitrate(bitrate) },
                        label = { Text(bitrate.label) }
                    )
                }
            }
        }

        SettingsSectionCard(title = "Audio") {
            AudioSourceOption.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isSessionActive) { onUpdateAudioSource(option) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = if (settings.audioSource == option) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (settings.audioSource == option) FontWeight.SemiBold else FontWeight.Normal
                        )
                        Text(
                            text = option.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (settings.audioSource == option) {
                        Text(
                            text = "Active",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (settings.audioSource.requiresRecordAudio && !hasAudioPermission) {
                FilledTonalButton(onClick = onRequestAudioPermission) {
                    Text("Grant Record Audio Permission")
                }
            }
        }

        SettingsSectionCard(title = "Controls & Timer") {
            Text("Countdown Before Recording", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CountdownOption.entries.forEach { option ->
                    FilterChip(
                        selected = settings.countdown == option,
                        enabled = !isSessionActive,
                        onClick = { onUpdateCountdown(option) },
                        label = { Text(option.label) }
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Floating Overlay Controls", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (hasOverlayPermission) {
                            "Permission granted"
                        } else {
                            "Tap to allow Display over other apps"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.floatingControlsEnabled,
                    enabled = !isSessionActive,
                    onCheckedChange = { enabled ->
                        onUpdateFloatingControls(enabled)
                        if (enabled && !hasOverlayPermission) {
                            onOpenOverlaySettings()
                        }
                    }
                )
            }

            if (!hasOverlayPermission) {
                OutlinedButton(onClick = onOpenOverlaySettings) {
                    Text("Open Overlay Permission Settings")
                }
            }
        }

        SettingsSectionCard(title = "Notifications While Recording") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Silence Incoming Notifications (DND)", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (hasDndAccess) {
                            "Automatically turns on Do Not Disturb during recording and restores it when stopped"
                        } else {
                            "Requires Do Not Disturb access permission"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.silenceIncomingNotifications,
                    enabled = !isSessionActive,
                    onCheckedChange = { enabled ->
                        onUpdateSilenceIncomingNotifications(enabled)
                        if (enabled && !hasDndAccess) {
                            onOpenDndSettings()
                        }
                    }
                )
            }

            if (!hasDndAccess) {
                OutlinedButton(onClick = onOpenDndSettings) {
                    Text("Grant Do Not Disturb Access")
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hide App Recording Notification", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Hides the status bar icon and suppresses recording notification popups",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.hideRecordingNotification,
                    enabled = !isSessionActive,
                    onCheckedChange = onUpdateHideRecordingNotification
                )
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Recordings are saved to Movies/ScreenRecorder. Note that some DRM-protected or banking apps block screen video or internal audio capture by Android system policy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
private fun VideoPlayerDialog(
    video: RecordedVideo,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            color = Color.Black
        ) {
            var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

            DisposableEffect(video.uri) {
                onDispose {
                    runCatching { videoViewRef?.stopPlayback() }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setVideoURI(video.uri)
                            setOnPreparedListener { mp ->
                                mp.isLooping = false
                                start()
                            }
                            videoViewRef = this
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .align(Alignment.Center)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopStart)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = video.displayName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close player",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameVideoDialog(
    video: RecordedVideo,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var nameInput by remember(video.id) {
        mutableStateOf(video.displayName.removeSuffix(".mp4"))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Recording") },
        text = {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                singleLine = true,
                label = { Text("File name") },
                suffix = { Text(".mp4") }
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(nameInput) },
                enabled = nameInput.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun RecordingStatus.isSessionActive(): Boolean {
    return this is RecordingStatus.Countdown ||
        this is RecordingStatus.Recording ||
        this is RecordingStatus.Paused ||
        this is RecordingStatus.Saving
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
