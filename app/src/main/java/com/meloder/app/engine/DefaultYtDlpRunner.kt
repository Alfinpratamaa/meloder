package com.meloder.app.engine

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.Platform
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File

class DefaultYtDlpRunner(
    private val engineManager: EngineManager,
) : YtDlpRunner {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun fetchMetadata(
        url: String,
        platform: Platform,
        cookieFile: File?,
        extraOptions: Map<String, String?>,
    ): Result<YtDlpVideoMetadata> = withContext(Dispatchers.IO) {
        val initResult = engineManager.ensureInitialized()
        if (initResult.isFailure) {
            return@withContext Result.failure(
                initResult.exceptionOrNull() ?: IllegalStateException("Engine failed to initialize"),
            )
        }

        val engineVersion = engineManager.getEngineVersion()
        val request = YoutubeDLRequest(url)
        request.addOption("--dump-single-json")

        val commonArgs = YtDlpOptionsBuilder.buildCommonArgs(
            platform = platform,
            cookieFilePath = cookieFile?.takeIf { it.isFile }?.absolutePath,
            playlistIndex = null,
            engineVersion = engineVersion,
            forMetadataOnly = true,
        )
        applyArgs(request, commonArgs)
        extraOptions.forEach { (option, value) ->
            if (value == null) {
                request.addOption(option)
            } else {
                request.addOption(option, value)
            }
        }

        try {
            // Explicit 4-arg call avoids Kotlin overload ambiguity in youtubedl-android 0.18.1
            val response = YoutubeDL.getInstance().execute(request, null, false, null)
            val rawOut = response.out.trim()
            if (rawOut.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException(response.err.ifBlank { "Empty metadata response" }),
                )
            }
            val jsonLine = rawOut.lineSequence()
                .map { it.trim() }
                .lastOrNull { it.startsWith("{") }
                ?: rawOut
            val root = json.parseToJsonElement(jsonLine).jsonObject
            Result.success(parseMetadataObject(root))
        } catch (e: YoutubeDL.CanceledException) {
            Result.failure(CancellationException("Metadata fetch canceled", e))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.failure(CancellationException("Metadata fetch interrupted", e))
        } catch (e: Exception) {
            val bounded = e.message?.takeLast(MAX_ERROR_CHARS)
            Result.failure(
                if (bounded != null && bounded != e.message) {
                    IllegalStateException(bounded, e.cause)
                } else {
                    e
                },
            )
        }
    }

    override suspend fun download(
        processId: String,
        url: String,
        platform: Platform,
        preset: DownloadPreset,
        outputDir: File,
        cookieFile: File?,
        playlistIndex: Int?,
        onProgress: (YtDlpProgress) -> Unit,
    ): Result<YtDlpDownloadResult> = withContext(Dispatchers.IO) {
        val initResult = engineManager.ensureInitialized()
        if (initResult.isFailure) {
            return@withContext Result.failure(
                initResult.exceptionOrNull() ?: IllegalStateException("Engine failed to initialize"),
            )
        }

        if (!outputDir.exists()) outputDir.mkdirs()

        val engineVersion = engineManager.getEngineVersion()
        val request = YoutubeDLRequest(url)
        val outputTemplate = File(outputDir, "%(title).80s-%(id)s.%(ext)s").absolutePath
        request.addOption("-o", outputTemplate)

        val commonArgs = YtDlpOptionsBuilder.buildCommonArgs(
            platform = platform,
            cookieFilePath = cookieFile?.takeIf { it.isFile }?.absolutePath,
            playlistIndex = playlistIndex,
            engineVersion = engineVersion,
            forMetadataOnly = false,
        )
        applyArgs(request, commonArgs)
        applyArgs(request, YtDlpOptionsBuilder.buildFormatArgs(preset, platform))

        try {
            val response = YoutubeDL.getInstance().execute(
                request,
                processId,
                false,
            ) { progress: Float, etaInSeconds: Long, line: String ->
                val pct = if (progress in 0f..100f) progress.toInt().coerceIn(0, 100) else -1
                val eta = etaInSeconds.takeIf { it >= 0L }
                onProgress(
                    YtDlpProgress(
                        progressPercent = pct,
                        etaSeconds = eta,
                        line = line.take(MAX_PROGRESS_LINE_CHARS),
                    ),
                )
            }

            val outputFile = findDownloadedFile(outputDir)
                ?: return@withContext Result.failure(
                    IllegalStateException(
                        response.err.takeLast(MAX_ERROR_CHARS)
                            .ifBlank { "Download completed but no output file was found" },
                    ),
                )
            Result.success(YtDlpDownloadResult(outputFile = outputFile, exitCode = response.exitCode))
        } catch (e: YoutubeDL.CanceledException) {
            Result.failure(CancellationException("Download canceled", e))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.failure(CancellationException("Download interrupted", e))
        } catch (e: Exception) {
            val bounded = e.message?.takeLast(MAX_ERROR_CHARS)
            Result.failure(
                if (bounded != null && bounded != e.message) {
                    IllegalStateException(bounded, e.cause)
                } else {
                    e
                },
            )
        }
    }

    override fun cancel(processId: String): Boolean =
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }.getOrDefault(false)

    private fun applyArgs(request: YoutubeDLRequest, args: List<Pair<String, String?>>) {
        args.forEach { (option, value) ->
            if (value == null) {
                request.addOption(option)
            } else {
                request.addOption(option, value)
            }
        }
    }

    private fun findDownloadedFile(outputDir: File): File? {
        val candidates = outputDir.listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.length() > 0L &&
                    !file.name.endsWith(".part", ignoreCase = true) &&
                    !file.name.endsWith(".ytdl", ignoreCase = true) &&
                    !file.name.endsWith(".temp", ignoreCase = true)
            }
            .orEmpty()
        return candidates.maxByOrNull { it.lastModified() }
            ?: candidates.maxByOrNull { it.length() }
    }

    private fun parseMetadataObject(obj: JsonObject): YtDlpVideoMetadata {
        val formats = (obj["formats"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.map { f ->
                YtDlpFormatMetadata(
                    formatId = f.string("format_id"),
                    ext = f.string("ext"),
                    width = f.int("width"),
                    height = f.int("height"),
                    vcodec = f.string("vcodec"),
                    acodec = f.string("acodec"),
                    url = f.string("url"),
                    fileSizeBytes = f.long("filesize") ?: f.long("filesize_approx"),
                )
            }
            .orEmpty()

        val entries = (obj["entries"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.map(::parseMetadataObject)
            .orEmpty()

        val headers = (obj["http_headers"] as? JsonObject)
            ?.entries
            ?.mapNotNull { (k, v) ->
                val value = (v as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                k to value
            }
            ?.toMap()
            .orEmpty()

        val liveStatus = obj.string("live_status")?.lowercase()
        val isLive = obj.bool("is_live") == true ||
            liveStatus == "is_live" ||
            liveStatus == "is_upcoming"

        val durationSeconds = obj.double("duration")?.toLong()?.takeIf { it >= 0L }

        return YtDlpVideoMetadata(
            id = obj.string("id"),
            title = obj.string("title") ?: obj.string("fulltitle"),
            uploader = obj.string("uploader"),
            uploaderId = obj.string("uploader_id"),
            channel = obj.string("channel"),
            thumbnail = obj.string("thumbnail"),
            durationSeconds = durationSeconds,
            ext = obj.string("ext"),
            webpageUrl = obj.string("webpage_url"),
            directUrl = obj.string("url"),
            httpHeaders = headers,
            isLive = isLive,
            formats = formats,
            entries = entries,
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private companion object {
        const val MAX_PROGRESS_LINE_CHARS = 240
        const val MAX_ERROR_CHARS = 500
    }
}
