package com.meloder.app.data.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import com.meloder.app.engine.DeviceMemoryProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException

enum class MediaCollection {
    MOVIES,
    PICTURES,
    MUSIC,
}

/**
 * Pure-JVM MediaStore path, filename sanitization, and MIME type rules.
 */
object MediaStorePathHelper {

    fun collectionFor(
        mediaType: MediaType,
        preset: DownloadPreset,
    ): MediaCollection = when {
        mediaType == MediaType.AUDIO || preset.isAudioOnly -> MediaCollection.MUSIC
        mediaType == MediaType.IMAGE ||
            preset == DownloadPreset.GIF_CONVERT ||
            preset == DownloadPreset.IMAGE_ORIGINAL ||
            (mediaType == MediaType.GIF && preset != DownloadPreset.GIF_MP4) ->
            MediaCollection.PICTURES
        else -> MediaCollection.MOVIES
    }

    fun relativePathFor(
        platform: Platform,
        mediaType: MediaType,
        preset: DownloadPreset,
    ): String {
        val root = when (collectionFor(mediaType, preset)) {
            MediaCollection.MOVIES -> "Movies"
            MediaCollection.PICTURES -> "Pictures"
            MediaCollection.MUSIC -> "Music"
        }
        return "$root/Meloder/${platform.folderName}"
    }

    fun resolveExtension(
        stagedFileName: String,
        preset: DownloadPreset,
        mimeTypeHint: String? = null,
    ): String {
        val fromFile = stagedFileName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
            .takeIf { it.isNotBlank() && it.length in 2..5 && it.all(Char::isLetterOrDigit) }

        if (fromFile != null && fromFile != "tmp" && fromFile != "bin" && fromFile != "part") {
            return if (fromFile == "jpeg") "jpg" else fromFile
        }

        val fromMime = when (mimeTypeHint?.substringBefore(';')?.trim()?.lowercase()) {
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/mpeg" -> "mp3"
            "audio/ogg", "audio/opus" -> "opus"
            "image/gif" -> "gif"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> null
        }

        return fromMime ?: preset.outputExtension
    }

    fun sanitizeFileName(
        rawTitle: String,
        extension: String,
        maxBaseLength: Int = 80,
    ): String {
        val cleaned = rawTitle
            .replace(INVALID_FILENAME_CHARS, " ")
            .replace(WHITESPACE_RUN, " ")
            .trim()
            .trim('.', ' ', '-')
            .take(maxBaseLength)
            .trimEnd('.', ' ', '-')
            .ifBlank { "meloder_media" }

        val cleanExt = extension.trim().trimStart('.').lowercase().ifBlank { "bin" }
        return "$cleaned.$cleanExt"
    }

    fun mimeTypeFor(
        extension: String,
        mediaType: MediaType,
        preset: DownloadPreset,
        mimeTypeHint: String? = null,
    ): String {
        val normalizedExt = extension.trim().trimStart('.').lowercase()
        return when (normalizedExt) {
            "mp4" -> "video/mp4"
            "webm" -> if (preset.isAudioOnly || mediaType == MediaType.AUDIO) "audio/webm" else "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "aac" -> "audio/aac"
            "ogg", "opus" -> "audio/ogg"
            "gif" -> "image/gif"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> mimeTypeHint?.substringBefore(';')?.trim()?.lowercase()
                ?.takeIf { it.contains('/') }
                ?: when (collectionFor(mediaType, preset)) {
                    MediaCollection.MOVIES -> "video/mp4"
                    MediaCollection.PICTURES -> "image/jpeg"
                    MediaCollection.MUSIC -> "audio/mp4"
                }
        }
    }

    private val INVALID_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val WHITESPACE_RUN = Regex("""\s+""")
}

class AndroidMediaStoreWriter(
    context: Context,
) : MediaStoreWriter {

    private val appContext = context.applicationContext

    override suspend fun saveToMediaStore(
        stagedFile: File,
        platform: Platform,
        mediaType: MediaType,
        preset: DownloadPreset,
        suggestedTitle: String,
        mimeTypeHint: String?,
    ): Result<SavedMediaResult> = withContext(Dispatchers.IO) {
        if (!stagedFile.isFile || stagedFile.length() == 0L) {
            return@withContext Result.failure(
                IOException("Staged download file is missing or empty."),
            )
        }

        val collection = MediaStorePathHelper.collectionFor(mediaType, preset)
        val relativePath = MediaStorePathHelper.relativePathFor(platform, mediaType, preset)
        val extension = MediaStorePathHelper.resolveExtension(stagedFile.name, preset, mimeTypeHint)
        val fileName = MediaStorePathHelper.sanitizeFileName(suggestedTitle, extension)
        val mimeType = MediaStorePathHelper.mimeTypeFor(extension, mediaType, preset, mimeTypeHint)

        val collectionUri = when (collection) {
            MediaCollection.MOVIES -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            MediaCollection.PICTURES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            MediaCollection.MUSIC -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$relativePath/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            when (collection) {
                MediaCollection.MOVIES -> {
                    put(MediaStore.Video.Media.TITLE, fileName.substringBeforeLast('.'))
                }
                MediaCollection.MUSIC -> {
                    put(MediaStore.Audio.Media.TITLE, fileName.substringBeforeLast('.'))
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                }
                MediaCollection.PICTURES -> {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                }
            }
        }

        // Guard against missing shared storage (e.g., ejected/unmounted state)
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) {
            return@withContext Result.failure(
                IOException("Shared storage is not mounted."),
            )
        }

        val resolver = appContext.contentResolver
        var insertedUri: Uri? = null
        try {
            val uri = resolver.insert(collectionUri, values)
                ?: return@withContext Result.failure(
                    IOException("Failed to create MediaStore entry for $fileName"),
                )
            insertedUri = uri

            val outputStream = resolver.openOutputStream(uri)
                ?: throw IOException("Failed to open MediaStore output stream.")

            outputStream.use { out ->
                FileInputStream(stagedFile).use { input ->
                    input.copyTo(out, bufferSize = DeviceMemoryProfile.STREAM_BUFFER_SIZE)
                }
            }

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, finalizeValues, null, null)

            Result.success(
                SavedMediaResult(
                    mediaStoreUri = uri.toString(),
                    relativePath = relativePath,
                    fileName = fileName,
                    mimeType = mimeType,
                ),
            )
        } catch (e: Exception) {
            insertedUri?.let { uri ->
                runCatching { resolver.delete(uri, null, null) }
            }
            Result.failure(e)
        }
    }

    override suspend fun deleteMediaUri(mediaStoreUri: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(mediaStoreUri)
                appContext.contentResolver.delete(uri, null, null) > 0
            }.getOrDefault(false)
        }
}
