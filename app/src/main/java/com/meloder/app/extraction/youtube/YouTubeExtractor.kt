package com.meloder.app.extraction.youtube

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionError
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionEngine
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaItem
import com.meloder.app.domain.model.MediaPreview
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import com.meloder.app.engine.YtDlpRunner
import com.meloder.app.engine.YtDlpVideoMetadata
import com.meloder.app.extraction.ExtractionErrorMapper
import com.meloder.app.extraction.PlatformExtractor
import com.meloder.app.extraction.UrlMediaHint
import com.meloder.app.extraction.UrlNormalizer
import java.io.File

class YouTubeExtractor(
    private val ytDlpRunner: YtDlpRunner,
) : PlatformExtractor {

    override val platform: Platform = Platform.YOUTUBE

    override fun canHandle(url: String): Boolean {
        val match = UrlNormalizer.matchCanonicalUrl(url) ?: return false
        return match.platform == Platform.YOUTUBE && !match.isUnsupported
    }

    override suspend fun resolveMedia(
        url: String,
        cookieFile: File?,
    ): ExtractionResult {
        val match = UrlNormalizer.matchCanonicalUrl(url)
        if (match == null || match.platform != Platform.YOUTUBE) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("This isn't a recognized YouTube link.", url),
            )
        }
        if (match.isUnsupported) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported(
                    "YouTube playlists aren't supported directly. Paste individual video or Short links instead.",
                    match.canonicalUrl,
                ),
            )
        }

        val metadataResult = ytDlpRunner.fetchMetadata(
            url = match.canonicalUrl,
            platform = Platform.YOUTUBE,
            cookieFile = cookieFile,
        )
        val metadata = metadataResult.getOrElse { error ->
            return ExtractionResult.Failure(
                ExtractionErrorMapper.fromYtDlpError(Platform.YOUTUBE, error, error.message),
            )
        }

        return buildPreviewFromMetadata(
            metadata = metadata,
            canonicalUrl = match.canonicalUrl,
            fallbackId = match.contentId,
            mediaHint = match.mediaHint,
        )
    }

    internal fun buildPreviewFromMetadata(
        metadata: YtDlpVideoMetadata,
        canonicalUrl: String,
        fallbackId: String? = null,
        mediaHint: UrlMediaHint = UrlMediaHint.VIDEO,
    ): ExtractionResult {
        if (metadata.isLive || mediaHint == UrlMediaHint.LIVE && metadata.durationSeconds == null) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.LIVE_OR_UPCOMING,
                    message = "Live streams and upcoming premieres aren't supported yet.",
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                ),
            )
        }

        val videoFormats = metadata.formats.filter {
            !it.vcodec.isNullOrBlank() && it.vcodec != "none"
        }
        val audioFormats = metadata.formats.filter {
            !it.acodec.isNullOrBlank() && it.acodec != "none"
        }
        val availableHeights = videoFormats
            .mapNotNull { it.height }
            .filter { it > 0 }
            .distinct()
            .sortedDescending()

        val hasAnyFormats = metadata.formats.isNotEmpty()
        val hasVideo = if (hasAnyFormats) videoFormats.isNotEmpty() else true
        val hasAudio = if (hasAnyFormats) audioFormats.isNotEmpty() else true

        if (hasAnyFormats && !hasVideo && !hasAudio) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported(
                    "No downloadable video or audio streams were found for this YouTube link.",
                ),
            )
        }

        val presets = buildList {
            if (hasVideo) {
                add(DownloadPreset.VIDEO_BEST)
                val maxHeight = availableHeights.firstOrNull()
                if (maxHeight == null) {
                    add(DownloadPreset.VIDEO_1080P)
                    add(DownloadPreset.VIDEO_720P)
                    add(DownloadPreset.VIDEO_480P)
                } else {
                    if (maxHeight >= 1080) add(DownloadPreset.VIDEO_1080P)
                    if (maxHeight >= 720) add(DownloadPreset.VIDEO_720P)
                    if (maxHeight >= 480) add(DownloadPreset.VIDEO_480P)
                }
            }
            if (hasAudio) {
                add(DownloadPreset.AUDIO_M4A)
                add(DownloadPreset.AUDIO_MP3)
            }
        }

        val mediaType = if (!hasVideo && hasAudio) MediaType.AUDIO else MediaType.VIDEO
        val id = metadata.id ?: fallbackId ?: canonicalUrl.hashCode().toString()
        val title = metadata.title?.takeIf { it.isNotBlank() } ?: "YouTube video"
        val author = metadata.channel?.takeIf { it.isNotBlank() }
            ?: metadata.uploader?.takeIf { it.isNotBlank() }
        val authorHandle = metadata.uploaderId?.takeIf { it.isNotBlank() }
        val maxWidth = videoFormats.mapNotNull { it.width }.maxOrNull()
        val maxHeight = availableHeights.firstOrNull()

        val item = MediaItem(
            id = id,
            index = 0,
            mediaType = mediaType,
            title = title,
            thumbnailUrl = metadata.thumbnail,
            durationSeconds = metadata.durationSeconds,
            width = maxWidth,
            height = maxHeight,
            requestHeaders = metadata.httpHeaders,
            extractionEngine = ExtractionEngine.YTDLP,
            supportedPresets = presets,
            availableHeights = availableHeights,
        )

        return ExtractionResult.Success(
            MediaPreview(
                platform = Platform.YOUTUBE,
                sourceUrl = canonicalUrl,
                canonicalUrl = metadata.webpageUrl?.takeIf { it.isNotBlank() } ?: canonicalUrl,
                title = title,
                author = author,
                authorHandle = authorHandle,
                thumbnailUrl = metadata.thumbnail,
                thumbnailHeaders = metadata.httpHeaders,
                mediaType = mediaType,
                durationSeconds = metadata.durationSeconds,
                items = listOf(item),
            ),
        )
    }
}
