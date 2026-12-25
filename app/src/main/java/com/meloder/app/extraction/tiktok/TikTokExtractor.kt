package com.meloder.app.extraction.tiktok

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
import com.meloder.app.extraction.HtmlParseUtils
import com.meloder.app.extraction.PlatformExtractor
import com.meloder.app.extraction.UrlMediaHint
import com.meloder.app.extraction.UrlNormalizer
import com.meloder.app.extraction.asArrayOrNull
import com.meloder.app.extraction.asIntOrNull
import com.meloder.app.extraction.asLongOrNull
import com.meloder.app.extraction.asObjectOrNull
import com.meloder.app.extraction.asStringOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

class TikTokExtractor(
    private val ytDlpRunner: YtDlpRunner,
    private val okHttpClient: OkHttpClient,
) : PlatformExtractor {

    override val platform: Platform = Platform.TIKTOK

    override fun canHandle(url: String): Boolean {
        val match = UrlNormalizer.matchCanonicalUrl(url) ?: return false
        return match.platform == Platform.TIKTOK && !match.isUnsupported
    }

    override suspend fun resolveMedia(
        url: String,
        cookieFile: File?,
    ): ExtractionResult {
        val match = UrlNormalizer.matchCanonicalUrl(url)
        if (match == null || match.platform != Platform.TIKTOK) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("This isn't a recognized TikTok link.", url),
            )
        }
        if (match.isUnsupported) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("TikTok live streams aren't supported yet.", match.canonicalUrl),
            )
        }

        if (match.mediaHint == UrlMediaHint.PHOTO_OR_SLIDESHOW) {
            return fetchUniversalData(match.canonicalUrl)
        }

        val ytDlpResult = ytDlpRunner.fetchMetadata(
            url = match.canonicalUrl,
            platform = Platform.TIKTOK,
            cookieFile = cookieFile,
        )

        if (ytDlpResult.isSuccess) {
            val preview = previewFromYtDlp(ytDlpResult.getOrThrow(), match.canonicalUrl, match.contentId)
            if (preview != null) {
                return ExtractionResult.Success(preview)
            }
        }

        val ytDlpError = ytDlpResult.exceptionOrNull()?.let {
            ExtractionErrorMapper.fromYtDlpError(Platform.TIKTOK, it, it.message)
        }

        if (ytDlpError != null && ytDlpError.code in TERMINAL_ERROR_CODES) {
            return ExtractionResult.Failure(ytDlpError)
        }

        val nativeResult = fetchUniversalData(match.canonicalUrl)
        return when (nativeResult) {
            is ExtractionResult.Success -> nativeResult
            is ExtractionResult.Failure -> ExtractionResult.Failure(ytDlpError ?: nativeResult.error)
        }
    }

    private suspend fun fetchUniversalData(canonicalUrl: String): ExtractionResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(canonicalUrl)
                .get()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", TIKTOK_REFERER)
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val body = HtmlParseUtils.readBoundedBody(response)
                    if (!response.isSuccessful) {
                        return@withContext ExtractionResult.Failure(
                            ExtractionErrorMapper.fromHttpStatus(Platform.TIKTOK, response.code, body),
                        )
                    }
                    parseUniversalData(body, canonicalUrl)
                }
            } catch (e: IOException) {
                ExtractionResult.Failure(ExtractionErrorMapper.fromNetworkException(Platform.TIKTOK, e))
            }
        }

    internal fun parseUniversalData(html: String, canonicalUrl: String): ExtractionResult {
        val scriptMatch = universalDataScriptRegex.find(html)
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.schemaDrift(
                    platform = Platform.TIKTOK,
                    message = "TikTok changed its page structure or blocked anonymous access.",
                    details = "Missing __UNIVERSAL_DATA_FOR_REHYDRATION__ script block",
                ),
            )

        val root = try {
            json.parseToJsonElement(scriptMatch.groupValues[1].trim()).asObjectOrNull()
                ?: return ExtractionResult.Failure(
                    ExtractionErrorMapper.schemaDrift(
                        platform = Platform.TIKTOK,
                        message = "Couldn't read TikTok post metadata.",
                        details = "Expected JSON object root",
                    ),
                )
        } catch (e: Exception) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.schemaDrift(
                    platform = Platform.TIKTOK,
                    message = "Couldn't read TikTok post metadata.",
                    details = e.message,
                ),
            )
        }

        val defaultScope = root["__DEFAULT_SCOPE__"].asObjectOrNull()
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.schemaDrift(
                    platform = Platform.TIKTOK,
                    message = "TikTok page data is missing expected fields.",
                    details = "Missing __DEFAULT_SCOPE__",
                ),
            )

        val videoDetail = defaultScope["webapp.video-detail"].asObjectOrNull()
            ?: defaultScope["webapp.reflow.video.detail"].asObjectOrNull()
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.schemaDrift(
                    platform = Platform.TIKTOK,
                    message = "TikTok page data is missing post details.",
                    details = "Missing webapp.video-detail",
                ),
            )

        val statusCode = videoDetail["statusCode"].asIntOrNull() ?: 0
        val statusMsg = videoDetail["statusMsg"].asStringOrNull().orEmpty()
        if (statusCode != 0) {
            return ExtractionResult.Failure(mapTikTokStatusCode(statusCode, statusMsg))
        }

        val itemStruct = videoDetail["itemInfo"].asObjectOrNull()?.get("itemStruct").asObjectOrNull()
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.schemaDrift(
                    platform = Platform.TIKTOK,
                    message = "TikTok post payload was empty.",
                    details = "Missing itemInfo.itemStruct",
                ),
            )

        val id = itemStruct["id"].asStringOrNull() ?: canonicalUrl.substringAfterLast('/').ifBlank { "tiktok" }
        val desc = itemStruct["desc"].asStringOrNull()?.takeIf { it.isNotBlank() }
        val authorObj = itemStruct["author"].asObjectOrNull()
        val authorHandle = authorObj?.get("uniqueId").asStringOrNull()?.takeIf { it.isNotBlank() }
        val authorName = authorObj?.get("nickname").asStringOrNull()?.takeIf { it.isNotBlank() }
            ?: authorHandle
        val title = desc ?: authorHandle?.let { "TikTok by @$it" } ?: "TikTok post"
        val headers = defaultMediaHeaders()

        val imagePost = itemStruct["imagePost"].asObjectOrNull()
        if (imagePost != null) {
            val imagesArray = imagePost["images"].asArrayOrNull() ?: JsonArray(emptyList())
            val items = mutableListOf<MediaItem>()
            imagesArray.forEachIndexed { idx, element ->
                val obj = element.asObjectOrNull() ?: return@forEachIndexed
                val imageUrlObj = obj["imageURL"].asObjectOrNull() ?: return@forEachIndexed
                val urlList = imageUrlObj["urlList"].asArrayOrNull() ?: return@forEachIndexed
                val bestImageUrl = urlList.firstNotNullOfOrNull {
                    it.asStringOrNull()?.takeIf(String::isNotBlank)
                } ?: return@forEachIndexed
                val width = obj["imageWidth"].asIntOrNull()
                val height = obj["imageHeight"].asIntOrNull()
                items += MediaItem(
                    id = "${id}_img_$idx",
                    index = items.size,
                    mediaType = MediaType.IMAGE,
                    title = "$title (${idx + 1})",
                    thumbnailUrl = bestImageUrl,
                    width = width,
                    height = height,
                    directMediaUrl = bestImageUrl,
                    requestHeaders = headers,
                    extractionEngine = ExtractionEngine.DIRECT_HTTP,
                    supportedPresets = listOf(DownloadPreset.IMAGE_ORIGINAL),
                    mimeTypeHint = inferImageMime(bestImageUrl),
                )
            }

            val musicObj = itemStruct["music"].asObjectOrNull()
            val musicUrl = musicObj?.get("playUrl").asStringOrNull()?.takeIf { it.isNotBlank() }
            val musicDuration = musicObj?.get("duration").asLongOrNull()
            if (musicUrl != null) {
                val musicTitle = musicObj?.get("title").asStringOrNull()?.takeIf { it.isNotBlank() }
                    ?: "Original sound"
                items += MediaItem(
                    id = "${id}_audio",
                    index = items.size,
                    mediaType = MediaType.AUDIO,
                    title = musicTitle,
                    thumbnailUrl = musicObj?.get("coverLarge").asStringOrNull()
                        ?: musicObj?.get("coverMedium").asStringOrNull(),
                    durationSeconds = musicDuration,
                    directMediaUrl = musicUrl,
                    requestHeaders = headers,
                    extractionEngine = ExtractionEngine.DIRECT_HTTP,
                    supportedPresets = listOf(DownloadPreset.AUDIO_MP3),
                    mimeTypeHint = "audio/mpeg",
                )
            }

            if (items.isEmpty()) {
                return ExtractionResult.Failure(
                    ExtractionErrorMapper.unsupported("No downloadable slides were found in this TikTok photo post."),
                )
            }

            val previewType = if (items.size > 1) MediaType.CAROUSEL else MediaType.IMAGE
            return ExtractionResult.Success(
                MediaPreview(
                    platform = Platform.TIKTOK,
                    sourceUrl = canonicalUrl,
                    canonicalUrl = canonicalUrl,
                    title = title,
                    author = authorName,
                    authorHandle = authorHandle?.let { "@$it" },
                    thumbnailUrl = items.firstOrNull { it.mediaType == MediaType.IMAGE }?.thumbnailUrl,
                    thumbnailHeaders = headers,
                    mediaType = previewType,
                    durationSeconds = musicDuration,
                    items = items,
                ),
            )
        }

        val videoObj = itemStruct["video"].asObjectOrNull()
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("No video or photo slides found in this TikTok post."),
            )

        val playAddr = videoObj["playAddr"].asStringOrNull()?.takeIf { it.isNotBlank() }
        val downloadAddr = videoObj["downloadAddr"].asStringOrNull()?.takeIf { it.isNotBlank() }
        val bestVideoUrl = playAddr ?: downloadAddr
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.schemaDrift(
                    platform = Platform.TIKTOK,
                    message = "TikTok didn't return a playable video URL for this post.",
                    details = "Missing video.playAddr and video.downloadAddr",
                ),
            )

        val coverUrl = videoObj["originCover"].asStringOrNull()
            ?: videoObj["cover"].asStringOrNull()
        val duration = videoObj["duration"].asLongOrNull()
        val width = videoObj["width"].asIntOrNull()
        val height = videoObj["height"].asIntOrNull()
        val heights = buildList {
            height?.takeIf { it > 0 }?.let(::add)
            videoObj["bitrateInfo"].asArrayOrNull()?.forEach { entry ->
                entry.asObjectOrNull()?.get("PlayAddr").asObjectOrNull()?.get("Height").asIntOrNull()
                    ?.takeIf { it > 0 }
                    ?.let(::add)
            }
        }.distinct().sortedDescending()

        val videoItem = MediaItem(
            id = id,
            index = 0,
            mediaType = MediaType.VIDEO,
            title = title,
            thumbnailUrl = coverUrl,
            durationSeconds = duration,
            width = width,
            height = height,
            directMediaUrl = bestVideoUrl,
            requestHeaders = headers,
            extractionEngine = ExtractionEngine.DIRECT_HTTP,
            supportedPresets = listOf(DownloadPreset.VIDEO_BEST),
            availableHeights = heights,
            mimeTypeHint = "video/mp4",
        )

        return ExtractionResult.Success(
            MediaPreview(
                platform = Platform.TIKTOK,
                sourceUrl = canonicalUrl,
                canonicalUrl = canonicalUrl,
                title = title,
                author = authorName,
                authorHandle = authorHandle?.let { "@$it" },
                thumbnailUrl = coverUrl,
                thumbnailHeaders = headers,
                mediaType = MediaType.VIDEO,
                durationSeconds = duration,
                items = listOf(videoItem),
            ),
        )
    }

    private fun previewFromYtDlp(
        metadata: YtDlpVideoMetadata,
        canonicalUrl: String,
        fallbackId: String?,
    ): MediaPreview? {
        val videoFormats = metadata.formats.filter {
            !it.vcodec.isNullOrBlank() && it.vcodec != "none"
        }
        val availableHeights = videoFormats.mapNotNull { it.height }.filter { it > 0 }.distinct().sortedDescending()
        val maxHeight = availableHeights.firstOrNull()
        val presets = buildList {
            add(DownloadPreset.VIDEO_BEST)
            if (maxHeight == null || maxHeight >= 1080) add(DownloadPreset.VIDEO_1080P)
            if (maxHeight == null || maxHeight >= 720) add(DownloadPreset.VIDEO_720P)
            if (maxHeight == null || maxHeight >= 480) add(DownloadPreset.VIDEO_480P)
            add(DownloadPreset.AUDIO_M4A)
            add(DownloadPreset.AUDIO_MP3)
        }
        val headers = defaultMediaHeaders() + metadata.httpHeaders
        val title = metadata.title?.takeIf { it.isNotBlank() } ?: "TikTok video"
        val author = metadata.uploader?.takeIf { it.isNotBlank() } ?: metadata.channel?.takeIf { it.isNotBlank() }
        val handle = metadata.uploaderId?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("@")) it else "@$it"
        }
        val item = MediaItem(
            id = metadata.id ?: fallbackId ?: canonicalUrl.hashCode().toString(),
            index = 0,
            mediaType = MediaType.VIDEO,
            title = title,
            thumbnailUrl = metadata.thumbnail,
            durationSeconds = metadata.durationSeconds,
            width = videoFormats.mapNotNull { it.width }.maxOrNull(),
            height = maxHeight,
            requestHeaders = headers,
            extractionEngine = ExtractionEngine.YTDLP,
            supportedPresets = presets,
            availableHeights = availableHeights,
            mimeTypeHint = "video/mp4",
        )
        return MediaPreview(
            platform = Platform.TIKTOK,
            sourceUrl = canonicalUrl,
            canonicalUrl = metadata.webpageUrl?.takeIf { it.isNotBlank() } ?: canonicalUrl,
            title = title,
            author = author,
            authorHandle = handle,
            thumbnailUrl = metadata.thumbnail,
            thumbnailHeaders = headers,
            mediaType = MediaType.VIDEO,
            durationSeconds = metadata.durationSeconds,
            items = listOf(item),
        )
    }

    private fun mapTikTokStatusCode(statusCode: Int, statusMsg: String): ExtractionError {
        val lowerMsg = statusMsg.lowercase()
        val detail = "TikTok statusCode $statusCode" + if (statusMsg.isNotBlank()) ": $statusMsg" else ""
        return when (statusCode) {
            10204 -> if (lowerMsg.contains("country") || lowerMsg.contains("region")) {
                ExtractionError(
                    code = ExtractionErrorCode.GEO_RESTRICTED,
                    message = "This TikTok post isn't available in your region.",
                    technicalDetails = detail,
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                )
            } else {
                ExtractionError(
                    code = ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
                    message = "This TikTok post was deleted, region-locked, or is unavailable.",
                    technicalDetails = detail,
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                )
            }

            10216, 10222 -> ExtractionError(
                code = ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK,
                message = "TikTok temporarily blocked or rate-limited this request. Wait a moment and retry.",
                technicalDetails = detail,
                suggestCookies = true,
                suggestEngineUpdate = false,
            )

            10215, 10221, 10223 -> ExtractionError(
                code = ExtractionErrorCode.PRIVATE,
                message = "This TikTok post is private or restricted. Meloder only downloads publicly accessible posts.",
                technicalDetails = detail,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            else -> ExtractionErrorMapper.schemaDrift(
                platform = Platform.TIKTOK,
                message = "TikTok returned an error for this post (code $statusCode).",
                details = detail,
            )
        }
    }

    private fun inferImageMime(url: String): String = when {
        url.contains(".webp", ignoreCase = true) -> "image/webp"
        url.contains(".png", ignoreCase = true) -> "image/png"
        else -> "image/jpeg"
    }

    private fun defaultMediaHeaders(): Map<String, String> = mapOf(
        "User-Agent" to DESKTOP_USER_AGENT,
        "Referer" to TIKTOK_REFERER,
    )

    companion object {
        internal const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        internal const val TIKTOK_REFERER = "https://www.tiktok.com/"

        private val universalDataScriptRegex = Regex(
            """<script[^>]*id=["']__UNIVERSAL_DATA_FOR_REHYDRATION__["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val json = Json { ignoreUnknownKeys = true }
        private val TERMINAL_ERROR_CODES = setOf(
            ExtractionErrorCode.PRIVATE,
            ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
            ExtractionErrorCode.GEO_RESTRICTED,
            ExtractionErrorCode.DRM_PROTECTED,
        )
    }
}
