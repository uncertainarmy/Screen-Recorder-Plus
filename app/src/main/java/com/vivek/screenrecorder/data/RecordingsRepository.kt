package com.vivek.screenrecorder.data

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import com.vivek.screenrecorder.model.RecordedVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface DeleteResult {
    data object Success : DeleteResult
    data class RequiresConfirmation(val intentSender: IntentSender) : DeleteResult
    data class Failure(val error: String) : DeleteResult
}

class RecordingsRepository(context: Context) {

    private val resolver = context.applicationContext.contentResolver

    fun createPendingVideoUri(): Pair<Uri, String>? {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "ScreenRec_$timestamp.mp4"
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values) ?: return null
        return uri to displayName
    }

    fun finalizePendingVideo(uri: Uri, durationMs: Long) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.IS_PENDING, 0)
            if (durationMs > 0L) {
                put(MediaStore.Video.Media.DURATION, durationMs)
            }
        }
        runCatching { resolver.update(uri, values, null, null) }
    }

    fun discardPendingVideo(uri: Uri) {
        runCatching { resolver.delete(uri, null, null) }
    }

    suspend fun getRecordings(): List<RecordedVideo> = withContext(Dispatchers.IO) {
        val list = mutableListOf<RecordedVideo>()
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DATE_ADDED,
        )
        val selection =
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Video.Media.IS_PENDING} = 0"
        val selectionArgs = arrayOf("%$FOLDER_NAME%")
        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        runCatching {
            resolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    list += RecordedVideo(
                        id = id,
                        uri = uri,
                        displayName = cursor.getString(nameCol) ?: "Screen Recording",
                        durationMs = cursor.getLong(durationCol),
                        sizeBytes = cursor.getLong(sizeCol),
                        width = cursor.getInt(widthCol),
                        height = cursor.getInt(heightCol),
                        dateAddedSec = cursor.getLong(dateCol),
                    )
                }
            }
        }
        list
    }

    suspend fun loadThumbnail(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            resolver.loadThumbnail(uri, Size(360, 240), null)
        }.getOrNull()
    }

    suspend fun renameVideo(uri: Uri, newNameWithoutExt: String): Boolean = withContext(Dispatchers.IO) {
        val cleanName = newNameWithoutExt.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (cleanName.isEmpty()) return@withContext false
        val finalName = if (cleanName.endsWith(".mp4", ignoreCase = true)) cleanName else "$cleanName.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, finalName)
        }
        runCatching {
            resolver.update(uri, values, null, null) > 0
        }.getOrDefault(false)
    }

    suspend fun deleteVideo(uri: Uri): DeleteResult = withContext(Dispatchers.IO) {
        try {
            val deleted = resolver.delete(uri, null, null)
            if (deleted > 0) DeleteResult.Success else DeleteResult.Failure("Unable to delete video.")
        } catch (securityException: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pendingIntent = MediaStore.createDeleteRequest(resolver, listOf(uri))
                DeleteResult.RequiresConfirmation(pendingIntent.intentSender)
            } else if (securityException is RecoverableSecurityException) {
                DeleteResult.RequiresConfirmation(securityException.userAction.actionIntent.intentSender)
            } else {
                DeleteResult.Failure(securityException.localizedMessage ?: "Permission denied")
            }
        } catch (e: Exception) {
            DeleteResult.Failure(e.localizedMessage ?: "Failed to delete recording")
        }
    }

    companion object {
        const val FOLDER_NAME = "ScreenRecorder"
    }
}
