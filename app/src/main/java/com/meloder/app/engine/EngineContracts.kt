package com.meloder.app.engine

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.EngineUpdateChannel
import com.meloder.app.domain.model.EngineUpdateResult
import com.meloder.app.domain.model.Platform
import java.io.File
import java.util.concurrent.ConcurrentHashMap

interface EngineManager {
    suspend fun ensureInitialized(): Result<Unit>
    suspend fun getEngineVersion(): String?
    suspend fun updateEngine(channel: EngineUpdateChannel): EngineUpdateResult
}

data class YtDlpFormatMetadata(
    val formatId: String? = null,
    val ext: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val vcodec: String? = null,
    val acodec: String? = null,
    val url: String? = null,
    val fileSizeBytes: Long? = null,
)

data class YtDlpVideoMetadata(
    val id: String? = null,
    val title: String? = null,
    val uploader: String? = null,
    val uploaderId: String? = null,
    val channel: String? = null,
    val thumbnail: String? = null,
    val durationSeconds: Long? = null,
    val ext: String? = null,
    val webpageUrl: String? = null,
    val directUrl: String? = null,
    val httpHeaders: Map<String, String> = emptyMap(),
    val isLive: Boolean = false,
    val formats: List<YtDlpFormatMetadata> = emptyList(),
    val entries: List<YtDlpVideoMetadata> = emptyList(),
)

data class YtDlpProgress(
    val progressPercent: Int, // -1 indeterminate, 0..100
    val etaSeconds: Long? = null,
    val line: String = "",
)

data class YtDlpDownloadResult(
    val outputFile: File,
    val exitCode: Int,
)

interface YtDlpRunner {
    suspend fun fetchMetadata(
        url: String,
        platform: Platform,
        cookieFile: File? = null,
        extraOptions: Map<String, String?> = emptyMap(),
    ): Result<YtDlpVideoMetadata>

    suspend fun download(
        processId: String,
        url: String,
        platform: Platform,
        preset: DownloadPreset,
        outputDir: File,
        cookieFile: File? = null,
        playlistIndex: Int? = null,
        onProgress: (YtDlpProgress) -> Unit = {},
    ): Result<YtDlpDownloadResult>

    fun cancel(processId: String): Boolean
}

interface FfmpegRunner {
    suspend fun convertMp4ToGif(
        processId: String,
        inputMp4: File,
        outputGif: File,
        fps: Int = 30,
        maxWidth: Int = 480,
    ): Result<File>

    fun cancel(processId: String): Boolean
}

class ActiveProcessRegistry {
    private val activeCancellers = ConcurrentHashMap<String, () -> Unit>()

    fun register(downloadId: String, onCancel: () -> Unit) {
        activeCancellers[downloadId] = onCancel
    }

    fun unregister(downloadId: String) {
        activeCancellers.remove(downloadId)
    }

    fun cancel(downloadId: String): Boolean {
        val canceller = activeCancellers.remove(downloadId) ?: return false
        runCatching { canceller.invoke() }
        return true
    }

    fun cancelAll() {
        val keys = activeCancellers.keys.toList()
        keys.forEach { cancel(it) }
    }
}
