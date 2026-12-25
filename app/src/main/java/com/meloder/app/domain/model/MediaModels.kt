package com.meloder.app.domain.model

enum class MediaType {
    VIDEO,
    AUDIO,
    IMAGE,
    GIF,
    CAROUSEL,
}

enum class PresetGroup {
    VIDEO,
    AUDIO,
    GIF,
    IMAGE,
}

enum class DownloadPreset(
    val label: String,
    val group: PresetGroup,
    val maxHeight: Int?,
    val outputExtension: String,
) {
    VIDEO_BEST(
        label = "Best",
        group = PresetGroup.VIDEO,
        maxHeight = null,
        outputExtension = "mp4",
    ),
    VIDEO_1080P(
        label = "1080p",
        group = PresetGroup.VIDEO,
        maxHeight = 1080,
        outputExtension = "mp4",
    ),
    VIDEO_720P(
        label = "720p",
        group = PresetGroup.VIDEO,
        maxHeight = 720,
        outputExtension = "mp4",
    ),
    VIDEO_480P(
        label = "480p",
        group = PresetGroup.VIDEO,
        maxHeight = 480,
        outputExtension = "mp4",
    ),
    AUDIO_M4A(
        label = "M4A",
        group = PresetGroup.AUDIO,
        maxHeight = null,
        outputExtension = "m4a",
    ),
    AUDIO_MP3(
        label = "MP3",
        group = PresetGroup.AUDIO,
        maxHeight = null,
        outputExtension = "mp3",
    ),
    GIF_CONVERT(
        label = "GIF",
        group = PresetGroup.GIF,
        maxHeight = null,
        outputExtension = "gif",
    ),
    GIF_MP4(
        label = "MP4",
        group = PresetGroup.GIF,
        maxHeight = null,
        outputExtension = "mp4",
    ),
    IMAGE_ORIGINAL(
        label = "Original",
        group = PresetGroup.IMAGE,
        maxHeight = null,
        outputExtension = "jpg",
    );

    val isVideo: Boolean get() = group == PresetGroup.VIDEO
    val isAudioOnly: Boolean get() = group == PresetGroup.AUDIO
    val isGif: Boolean get() = group == PresetGroup.GIF
    val isImage: Boolean get() = group == PresetGroup.IMAGE

    companion object {
        val videoPresets: List<DownloadPreset> = listOf(
            VIDEO_BEST,
            VIDEO_1080P,
            VIDEO_720P,
            VIDEO_480P,
        )

        val audioPresets: List<DownloadPreset> = listOf(
            AUDIO_M4A,
            AUDIO_MP3,
        )

        val gifPresets: List<DownloadPreset> = listOf(
            GIF_CONVERT,
            GIF_MP4,
        )

        fun availableFor(mediaType: MediaType): List<DownloadPreset> = when (mediaType) {
            MediaType.VIDEO -> videoPresets + audioPresets
            MediaType.AUDIO -> audioPresets
            MediaType.GIF -> gifPresets
            MediaType.IMAGE -> listOf(IMAGE_ORIGINAL)
            MediaType.CAROUSEL -> videoPresets + audioPresets + listOf(IMAGE_ORIGINAL)
        }

        fun defaultFor(mediaType: MediaType, settings: AppSettings): DownloadPreset = when (mediaType) {
            MediaType.VIDEO -> settings.defaultVideoPreset
            MediaType.AUDIO -> settings.defaultAudioPreset
            MediaType.GIF -> when (settings.defaultGifBehavior) {
                DefaultGifBehavior.CONVERT_TO_GIF -> GIF_CONVERT
                DefaultGifBehavior.KEEP_MP4 -> GIF_MP4
            }
            MediaType.IMAGE -> IMAGE_ORIGINAL
            MediaType.CAROUSEL -> settings.defaultVideoPreset
        }
    }
}

enum class ExtractionEngine {
    YTDLP,
    DIRECT_HTTP,
}

data class MediaItem(
    val id: String,
    val index: Int = 0,
    val mediaType: MediaType,
    val title: String,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val directMediaUrl: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val extractionEngine: ExtractionEngine = ExtractionEngine.YTDLP,
    val supportedPresets: List<DownloadPreset> = DownloadPreset.availableFor(mediaType),
    val availableHeights: List<Int> = emptyList(),
    val mimeTypeHint: String? = null,
    val ytDlpPlaylistIndex: Int? = null,
)

data class MediaPreview(
    val platform: Platform,
    val sourceUrl: String,
    val canonicalUrl: String = sourceUrl,
    val title: String,
    val author: String? = null,
    val authorHandle: String? = null,
    val thumbnailUrl: String? = null,
    val thumbnailHeaders: Map<String, String> = emptyMap(),
    val mediaType: MediaType,
    val durationSeconds: Long? = null,
    val items: List<MediaItem>,
    val extractedAtMillis: Long = System.currentTimeMillis(),
) {
    val isCarousel: Boolean get() = mediaType == MediaType.CAROUSEL || items.size > 1
}

data class EnqueueItemRequest(
    val item: MediaItem,
    val preset: DownloadPreset,
)

enum class DownloadStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED;

    val isActive: Boolean get() = this == QUEUED || this == RUNNING
    val isTerminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELED
    val canRetry: Boolean get() = this == FAILED || this == CANCELED || this == PAUSED
    val canCancel: Boolean get() = this == QUEUED || this == RUNNING || this == PAUSED
}

enum class DownloadFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    COMPLETED("Completed"),
    FAILED("Failed"),
}

data class DownloadBatch(
    val batchId: String,
    val sourceUrl: String,
    val platform: Platform,
    val title: String,
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val totalItems: Int,
    val createdAtMillis: Long,
)

data class DownloadTask(
    val id: String,
    val batchId: String? = null,
    val itemIndex: Int = 0,
    val platform: Platform,
    val sourceUrl: String,
    val directMediaUrl: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val extractionEngine: ExtractionEngine = ExtractionEngine.YTDLP,
    val ytDlpPlaylistIndex: Int? = null,
    val title: String,
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val mediaType: MediaType,
    val preset: DownloadPreset,
    val status: DownloadStatus,
    val progressPercent: Int = -1,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val speedBytesPerSec: Long? = null,
    val etaSeconds: Long? = null,
    val mediaStoreUri: String? = null,
    val relativePath: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val errorCode: ExtractionErrorCode? = null,
    val errorMessage: String? = null,
    val createdAtMillis: Long,
    val completedAtMillis: Long? = null,
)

data class DownloadBatchWithTasks(
    val batch: DownloadBatch,
    val tasks: List<DownloadTask>,
)

enum class ExtractionErrorCode {
    PRIVATE,
    DELETED_OR_UNAVAILABLE,
    LOGIN_REQUIRED,
    AGE_OR_NSFW_GATED,
    MEMBERS_OR_SUBSCRIPTION_ONLY,
    GEO_RESTRICTED,
    RATE_LIMITED_OR_BOT_CHECK,
    DRM_PROTECTED,
    LIVE_OR_UPCOMING,
    UNSUPPORTED_URL_OR_MEDIA,
    SCHEMA_DRIFT,
    NETWORK_ERROR,
    ENGINE_ERROR,
}

data class ExtractionError(
    val code: ExtractionErrorCode,
    val message: String,
    val technicalDetails: String? = null,
    val suggestCookies: Boolean = code in setOf(
        ExtractionErrorCode.LOGIN_REQUIRED,
        ExtractionErrorCode.AGE_OR_NSFW_GATED,
        ExtractionErrorCode.MEMBERS_OR_SUBSCRIPTION_ONLY,
        ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK,
    ),
    val suggestEngineUpdate: Boolean = code in setOf(
        ExtractionErrorCode.SCHEMA_DRIFT,
        ExtractionErrorCode.ENGINE_ERROR,
    ),
)

sealed interface ExtractionResult {
    data class Success(val preview: MediaPreview) : ExtractionResult
    data class Failure(val error: ExtractionError) : ExtractionResult
}

enum class EngineUpdateChannel(val displayName: String) {
    STABLE("Stable"),
    NIGHTLY("Nightly"),
}

sealed interface EngineUpdateResult {
    data class Updated(val version: String?) : EngineUpdateResult
    data class AlreadyUpToDate(val version: String?) : EngineUpdateResult
    data class RateLimited(val message: String) : EngineUpdateResult
    data class Failed(val message: String) : EngineUpdateResult
}

enum class DefaultGifBehavior(val displayName: String) {
    CONVERT_TO_GIF("Convert to GIF"),
    KEEP_MP4("Keep MP4"),
}

data class AppSettings(
    val defaultVideoPreset: DownloadPreset = DownloadPreset.VIDEO_1080P,
    val defaultAudioPreset: DownloadPreset = DownloadPreset.AUDIO_M4A,
    val defaultGifBehavior: DefaultGifBehavior = DefaultGifBehavior.CONVERT_TO_GIF,
    val maxConcurrentDownloads: Int = 2,
    val engineUpdateChannel: EngineUpdateChannel = EngineUpdateChannel.STABLE,
    val engineVersion: String? = null,
    val engineLastUpdatedMillis: Long? = null,
    val sharedCookiesEnabled: Boolean = false,
    val enabledCookiePlatforms: Set<Platform> = emptySet(),
) {
    init {
        require(maxConcurrentDownloads in 1..3) {
            "maxConcurrentDownloads must be in 1..3"
        }
    }
}

sealed interface CookieScope {
    data object Shared : CookieScope
    data class PlatformSpecific(val platform: Platform) : CookieScope
}

data class CookieInfo(
    val scope: CookieScope,
    val exists: Boolean,
    val cookieCount: Int = 0,
    val domains: Set<String> = emptySet(),
    val importedAtMillis: Long? = null,
)

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val isUpdateAvailable: Boolean,
    val releaseUrl: String,
    val releaseNotes: String? = null,
)
