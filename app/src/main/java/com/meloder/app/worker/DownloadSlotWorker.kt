package com.meloder.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.meloder.app.data.repository.DefaultDownloadRepository
import com.meloder.app.di.AppContainerProvider
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.DownloadStatus
import com.meloder.app.domain.model.DownloadTask
import com.meloder.app.domain.model.ExtractionEngine
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.engine.DeviceMemoryProfile
import com.meloder.app.engine.YtDlpProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.abs

class DownloadSlotWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    private val notificationManager = DownloadNotificationManager(appContext)

    override suspend fun doWork(): Result {
        val provider = applicationContext as? AppContainerProvider ?: return Result.failure()
        val container = provider.container
        val repository = container.downloadRepository as? DefaultDownloadRepository
            ?: return Result.failure()

        val slotIndex = inputData.getInt(DownloadWorkScheduler.KEY_SLOT_INDEX, 0)
        val notificationId = BASE_NOTIFICATION_ID + slotIndex

        while (true) {
            if (isStopped) return Result.success()

            val task = repository.claimNextQueuedTask() ?: return Result.success()
            promoteToForegroundSafely(notificationId, task.title, -1)

            val stagingDir = File(
                applicationContext.cacheDir,
                "${DownloadWorkScheduler.STAGING_ROOT_NAME}/${task.id}",
            )
            stagingDir.mkdirs()

            try {
                executeTask(
                    task = task,
                    stagingDir = stagingDir,
                    notificationId = notificationId,
                    repository = repository,
                )
            } catch (e: CancellationException) {
                val currentStatus = repository.getTaskStatus(task.id)
                if (currentStatus == DownloadStatus.RUNNING) {
                    repository.markFailedIfRunning(
                        downloadId = task.id,
                        errorCode = ExtractionErrorCode.ENGINE_ERROR,
                        errorMessage = "Download interrupted.",
                    )
                }
                if (isStopped) return Result.success()
            } finally {
                container.activeProcessRegistry.unregister(task.id)
                stagingDir.deleteRecursively()
            }
        }
    }

    private suspend fun executeTask(
        task: DownloadTask,
        stagingDir: File,
        notificationId: Int,
        repository: DefaultDownloadRepository,
    ) {
        val container = (applicationContext as AppContainerProvider).container
        val settings = container.settingsRepository.getCurrentSettings()
        val cookieFile = container.cookieStore.resolveCookieFileFor(task.platform, settings)

        var lastProgressEmitMillis = 0L
        var lastEmittedPercent = Int.MIN_VALUE
        suspend fun reportProgress(
            progressPercent: Int,
            downloadedBytes: Long = 0L,
            totalBytes: Long? = null,
            speedBytesPerSec: Long? = null,
            etaSeconds: Long? = null,
        ) {
            val now = System.currentTimeMillis()
            val timeElapsed = now - lastProgressEmitMillis
            val percentDelta = if (progressPercent in 0..100 && lastEmittedPercent in 0..100) {
                abs(progressPercent - lastEmittedPercent)
            } else {
                0
            }
            val shouldEmit = progressPercent == 100 ||
                lastEmittedPercent == Int.MIN_VALUE ||
                timeElapsed >= PROGRESS_THROTTLE_MS ||
                percentDelta >= PROGRESS_MIN_PERCENT_DELTA
            if (!shouldEmit) return

            lastProgressEmitMillis = now
            lastEmittedPercent = progressPercent
            repository.updateProgress(
                downloadId = task.id,
                progressPercent = progressPercent,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes,
                speedBytesPerSec = speedBytesPerSec,
                etaSeconds = etaSeconds,
            )
            notificationManager.updateProgress(notificationId, task.title, progressPercent)
        }

        val downloadResult: kotlin.Result<File> = when (task.extractionEngine) {
            ExtractionEngine.YTDLP -> {
                val processId = "ytdlp_${task.id}"
                container.activeProcessRegistry.register(task.id) {
                    container.ytDlpRunner.cancel(processId)
                }
                val progressChannel = Channel<YtDlpProgress>(
                    capacity = Channel.CONFLATED,
                )
                coroutineScope {
                    val consumer = launch {
                        for (snap in progressChannel) {
                            reportProgress(
                                progressPercent = snap.progressPercent,
                                etaSeconds = snap.etaSeconds,
                            )
                        }
                    }
                    try {
                        container.ytDlpRunner.download(
                            processId = processId,
                            url = task.sourceUrl,
                            platform = task.platform,
                            preset = task.preset,
                            outputDir = stagingDir,
                            cookieFile = cookieFile,
                            playlistIndex = task.ytDlpPlaylistIndex,
                            onProgress = { progress ->
                                progressChannel.trySend(progress)
                            },
                        ).map { it.outputFile }
                    } finally {
                        progressChannel.close()
                        consumer.join()
                    }
                }
            }

            ExtractionEngine.DIRECT_HTTP -> {
                downloadDirectWithRefresh(
                    task = task,
                    stagingDir = stagingDir,
                    repository = repository,
                    onProgress = ::reportProgress,
                )
            }
        }

        val stagedFile = downloadResult.getOrElse { error ->
            if (error is CancellationException) throw error
            val status = repository.getTaskStatus(task.id)
            if (status == DownloadStatus.PAUSED || status == DownloadStatus.CANCELED) return

            val message = error.message?.takeLast(MAX_ERROR_CHARS)
                ?.takeIf { it.isNotBlank() } ?: "Download failed."
            repository.markFailedIfRunning(
                downloadId = task.id,
                errorCode = classifyFailureCode(message),
                errorMessage = message,
            )
            notificationManager.notifyFailed(task.title, message)
            return
        }

        // Check if user paused or canceled while download finished
        val statusBeforePost = repository.getTaskStatus(task.id)
        if (statusBeforePost == DownloadStatus.PAUSED || statusBeforePost == DownloadStatus.CANCELED) {
            return
        }

        // Convert silent MP4 to animated GIF when requested
        val finalFile = if (
            task.preset == DownloadPreset.GIF_CONVERT &&
            !stagedFile.name.endsWith(".gif", ignoreCase = true)
        ) {
            reportProgress(-1)
            val gifFile = File(stagingDir, "${stagedFile.nameWithoutExtension}.gif")
            val ffmpegProcessId = "ffmpeg_${task.id}"
            container.activeProcessRegistry.register(task.id) {
                container.ffmpegRunner.cancel(ffmpegProcessId)
            }
            container.ffmpegRunner.convertMp4ToGif(
                processId = ffmpegProcessId,
                inputMp4 = stagedFile,
                outputGif = gifFile,
            ).getOrElse { error ->
                if (error is CancellationException) throw error
                val status = repository.getTaskStatus(task.id)
                if (status == DownloadStatus.PAUSED || status == DownloadStatus.CANCELED) return

                val msg = error.message?.takeLast(MAX_ERROR_CHARS)
                    ?.takeIf { it.isNotBlank() } ?: "GIF conversion failed."
                repository.markFailedIfRunning(
                    downloadId = task.id,
                    errorCode = ExtractionErrorCode.ENGINE_ERROR,
                    errorMessage = msg,
                )
                notificationManager.notifyFailed(task.title, msg)
                return
            }
        } else {
            stagedFile
        }

        // Persist final artifact to MediaStore
        val saved = container.mediaStoreWriter.saveToMediaStore(
            stagedFile = finalFile,
            platform = task.platform,
            mediaType = task.mediaType,
            preset = task.preset,
            suggestedTitle = task.title,
            mimeTypeHint = task.mimeType,
        ).getOrElse { error ->
            val msg = error.message?.takeIf { it.isNotBlank() } ?: "Could not save file to gallery."
            repository.markFailedIfRunning(
                downloadId = task.id,
                errorCode = ExtractionErrorCode.ENGINE_ERROR,
                errorMessage = msg,
            )
            notificationManager.notifyFailed(task.title, msg)
            return
        }

        repository.markCompleted(
            downloadId = task.id,
            mediaStoreUri = saved.mediaStoreUri,
            relativePath = saved.relativePath,
            fileName = saved.fileName,
            mimeType = saved.mimeType,
        )
        notificationManager.notifyCompleted(task.title, saved.relativePath)
    }

    private suspend fun downloadDirectWithRefresh(
        task: DownloadTask,
        stagingDir: File,
        repository: DefaultDownloadRepository,
        onProgress: suspend (Int, Long, Long?, Long?, Long?) -> Unit,
    ): kotlin.Result<File> {
        val initialUrl = task.directMediaUrl
            ?: return kotlin.Result.failure(
                IllegalStateException("Direct media URL is missing."),
            )

        val firstAttempt = streamDownload(
            task = task,
            url = initialUrl,
            headers = task.requestHeaders,
            stagingDir = stagingDir,
            onProgress = onProgress,
        )
        if (firstAttempt.isSuccess) return firstAttempt

        val firstError = firstAttempt.exceptionOrNull()
        if (firstError is CancellationException) return firstAttempt
        val isStaleUrl = (firstError as? HttpStatusException)?.code in setOf(403, 410)
        if (!isStaleUrl) return firstAttempt

        // Re-resolve short-lived CDN URL ONCE (e.g., TikTok/Instagram/Threads)
        val container = (applicationContext as AppContainerProvider).container
        val settings = container.settingsRepository.getCurrentSettings()
        val refreshed = container.extractorRegistry.resolve(
            rawUrl = task.sourceUrl,
            cookieFileProvider = { platform ->
                container.cookieStore.resolveCookieFileFor(platform, settings)
            },
        )
        val preview = (refreshed as? ExtractionResult.Success)?.preview
            ?: return firstAttempt
        val matchingItem = preview.items.firstOrNull { it.index == task.itemIndex }
            ?: preview.items.firstOrNull()
            ?: return firstAttempt
        val newUrl = matchingItem.directMediaUrl ?: return firstAttempt

        repository.updateDirectMediaSource(
            downloadId = task.id,
            directMediaUrl = newUrl,
            headers = matchingItem.requestHeaders,
        )

        return streamDownload(
            task = task,
            url = newUrl,
            headers = matchingItem.requestHeaders,
            stagingDir = stagingDir,
            onProgress = onProgress,
        )
    }

    private suspend fun streamDownload(
        task: DownloadTask,
        url: String,
        headers: Map<String, String>,
        stagingDir: File,
        onProgress: suspend (Int, Long, Long?, Long?, Long?) -> Unit,
    ): kotlin.Result<File> = withContext(Dispatchers.IO) {
        val container = (applicationContext as AppContainerProvider).container
        val requestBuilder = Request.Builder().url(url)
        headers.forEach { (key, value) ->
            requestBuilder.header(key, value)
        }
        val call: Call = container.okHttpClient.newCall(requestBuilder.build())
        container.activeProcessRegistry.register(task.id) { call.cancel() }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext kotlin.Result.failure(
                        HttpStatusException(response.code, "HTTP ${response.code} downloading media."),
                    )
                }

                val ext = inferExtensionFromResponse(
                    url = url,
                    contentType = response.header("Content-Type"),
                    fallback = task.preset.outputExtension,
                )
                val target = File(stagingDir, "download.$ext")
                val totalBytes = response.body.contentLength().takeIf { it > 0L }
                val startMillis = System.currentTimeMillis()
                var downloaded = 0L

                response.body.byteStream().use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(DeviceMemoryProfile.STREAM_BUFFER_SIZE)
                        while (true) {
                            if (call.isCanceled() || isStopped) {
                                target.delete()
                                throw CancellationException("Download canceled")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val elapsedSec = ((System.currentTimeMillis() - startMillis) / 1000.0)
                                .coerceAtLeast(0.25)
                            val speed = (downloaded / elapsedSec).toLong()
                            val pct = totalBytes?.let { ((downloaded * 100L) / it).toInt().coerceIn(0, 100) } ?: -1
                            val eta = if (totalBytes != null && speed > 0L) {
                                ((totalBytes - downloaded).coerceAtLeast(0L)) / speed
                            } else {
                                null
                            }
                            onProgress(pct, downloaded, totalBytes, speed, eta)
                        }
                    }
                }

                if (target.length() == 0L) {
                    target.delete()
                    return@withContext kotlin.Result.failure(IOException("Downloaded file is empty."))
                }
                kotlin.Result.success(target)
            }
        } catch (e: CancellationException) {
            kotlin.Result.failure(e)
        } catch (e: Exception) {
            if (call.isCanceled()) {
                kotlin.Result.failure(CancellationException("Download canceled", e))
            } else {
                kotlin.Result.failure(e)
            }
        }
    }

    private fun inferExtensionFromResponse(
        url: String,
        contentType: String?,
        fallback: String,
    ): String {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
        val fromMime = when (mime) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/mpeg" -> "mp3"
            "audio/ogg", "audio/opus" -> "opus"
            else -> null
        }
        if (fromMime != null) return fromMime

        val pathPart = url.substringBefore('?').substringBefore('#')
        val candidate = pathPart.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return candidate.takeIf {
            it in setOf("jpg", "jpeg", "png", "webp", "gif", "mp4", "webm", "m4a", "mp3", "opus")
        } ?: fallback
    }

    private fun classifyFailureCode(message: String): ExtractionErrorCode {
        val lower = message.lowercase()
        return when {
            lower.contains("private") -> ExtractionErrorCode.PRIVATE
            lower.contains("drm") -> ExtractionErrorCode.DRM_PROTECTED
            lower.contains("429") || lower.contains("rate limit") || lower.contains("not a bot") ->
                ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK
            lower.contains("login") || lower.contains("sign in") || lower.contains("401") ->
                ExtractionErrorCode.LOGIN_REQUIRED
            lower.contains("404") || lower.contains("unavailable") || lower.contains("removed") ->
                ExtractionErrorCode.DELETED_OR_UNAVAILABLE
            lower.contains("network") || lower.contains("timeout") || lower.contains("unable to resolve host") ->
                ExtractionErrorCode.NETWORK_ERROR
            else -> ExtractionErrorCode.ENGINE_ERROR
        }
    }

    private suspend fun promoteToForegroundSafely(
        notificationId: Int,
        title: String,
        progressPercent: Int,
    ) {
        val info = notificationManager.createForegroundInfo(notificationId, title, progressPercent)
        try {
            setForeground(info)
        } catch (_: IllegalStateException) {
            // Covers ForegroundServiceStartNotAllowedException (API 31+ subclass) when background-restricted
        }
    }

    private class HttpStatusException(val code: Int, message: String) : IOException(message)

    private companion object {
        const val BASE_NOTIFICATION_ID = 4100
        const val PROGRESS_THROTTLE_MS = 400L
        const val PROGRESS_MIN_PERCENT_DELTA = 2
        const val MAX_ERROR_CHARS = 500
    }
}
