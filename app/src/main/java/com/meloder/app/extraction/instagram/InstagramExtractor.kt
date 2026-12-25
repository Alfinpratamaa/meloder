package com.meloder.app.extraction.instagram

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
import com.meloder.app.extraction.asBooleanOrNull
import com.meloder.app.extraction.asIntOrNull
import com.meloder.app.extraction.asObjectOrNull
import com.meloder.app.extraction.asStringOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

class InstagramExtractor(
    private val ytDlpRunner: YtDlpRunner,
    private val okHttpClient: OkHttpClient,
) : PlatformExtractor {

    override val platform: Platform = Platform.INSTAGRAM

    override fun canHandle(url: String): Boolean {
        val match = UrlNormalizer.matchCanonicalUrl(url) ?: return false
        return match.platform == Platform.INSTAGRAM && !match.isUnsupported && match.mediaHint != UrlMediaHint.UNKNOWN
    }

    override suspend fun resolveMedia(
        url: String,
        cookieFile: File?,
    ): ExtractionResult {
        val match = UrlNormalizer.matchCanonicalUrl(url)
        if (match == null || match.platform != Platform.INSTAGRAM) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("This isn't a recognized Instagram link.", url),
            )
        }
        if (match.isUnsupported) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("Instagram audio pages aren't supported. Share the post or Reel link instead."),
            )
        }
        if (match.mediaHint == UrlMediaHint.UNKNOWN) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("Resolve Instagram /share/ links to their post or Reel URL first."),
            )
        }

        if (match.mediaHint == UrlMediaHint.STORY) {
            if (cookieFile == null) {
                return ExtractionResult.Failure(
                    ExtractionError(
                        code = ExtractionErrorCode.LOGIN_REQUIRED,
                        message = "Instagram Stories require a signed-in cookies.txt session. Import cookies in Settings to download Stories.",
                        suggestCookies = true,
                        suggestEngineUpdate = false,
                    ),
                )
            }
            return fetchViaYtDlp(match.canonicalUrl, match.contentId, cookieFile)
        }

        val shortcode = match.contentId
        if (match.mediaHint == UrlMediaHint.POST && !shortcode.isNullOrBlank()) {
            // Try native embed/SSR first for /p/ posts because yt-dlp drops images and fails on image-only posts.
            val nativeResult = fetchEmbedHtml(shortcode, match.canonicalUrl)
            if (nativeResult is ExtractionResult.Success) {
                return nativeResult
            }
            val nativeError = (nativeResult as ExtractionResult.Failure).error
            val ytDlpResult = fetchViaYtDlp(match.canonicalUrl, shortcode, cookieFile)
            return when (ytDlpResult) {
                is ExtractionResult.Success -> ytDlpResult
                is ExtractionResult.Failure -> ExtractionResult.Failure(
                    if (nativeError.code == ExtractionErrorCode.LOGIN_REQUIRED || ytDlpResult.error.code == ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA) {
                        nativeError
                    } else {
                        ytDlpResult.error
                    },
                )
            }
        }

        // For Reels and IG TV videos, try yt-dlp first then fallback to native embed HTML.
        val ytDlpResult = fetchViaYtDlp(match.canonicalUrl, shortcode, cookieFile)
        if (ytDlpResult is ExtractionResult.Success) {
            return ytDlpResult
        }
        val ytDlpError = (ytDlpResult as ExtractionResult.Failure).error
        if (ytDlpError.code in TERMINAL_ERROR_CODES || shortcode.isNullOrBlank()) {
            return ytDlpResult
        }

        val nativeResult = fetchEmbedHtml(shortcode, match.canonicalUrl)
        return when (nativeResult) {
            is ExtractionResult.Success -> nativeResult
            is ExtractionResult.Failure -> ytDlpResult
        }
    }

    private suspend fun fetchViaYtDlp(
        canonicalUrl: String,
        fallbackId: String?,
        cookieFile: File?,
    ): ExtractionResult {
        val metadataResult = ytDlpRunner.fetchMetadata(
            url = canonicalUrl,
            platform = Platform.INSTAGRAM,
            cookieFile = cookieFile,
        )
        val metadata = metadataResult.getOrElse { err ->
            return ExtractionResult.Failure(
                ExtractionErrorMapper.fromYtDlpError(Platform.INSTAGRAM, err, err.message),
            )
        }
        return previewFromYtDlp(metadata, canonicalUrl, fallbackId)
    }

    private suspend fun fetchEmbedHtml(shortcode: String, canonicalUrl: String): ExtractionResult =
        withContext(Dispatchers.IO) {
            val embedUrl = "https://www.instagram.com/p/$shortcode/embed/captioned/"
            val request = Request.Builder()
                .url(embedUrl)
                .get()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", INSTAGRAM_REFERER)
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val body = HtmlParseUtils.readBoundedBody(response)
                    if (!response.isSuccessful) {
                        return@withContext ExtractionResult.Failure(
                            ExtractionErrorMapper.fromHttpStatus(Platform.INSTAGRAM, response.code, body),
                        )
                    }
                    parseEmbedHtml(body, canonicalUrl)
                }
            } catch (e: IOException) {
                ExtractionResult.Failure(ExtractionErrorMapper.fromNetworkException(Platform.INSTAGRAM, e))
            }
        }

    internal fun parseEmbedHtml(html: String, canonicalUrl: String): ExtractionResult {
        val lowerHtml = html.lowercase()
        if (lowerHtml.contains("sorry, this page isn't available") ||
            lowerHtml.contains("page not found")
        ) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
                    message = "This Instagram post was deleted or isn't publicly available.",
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                ),
            )
        }

        val headers = defaultMediaHeaders()

        // 1) Try escaped contextJSON inside embed ServerJS payload.
        contextJsonRegex.find(html)?.let { match ->
            val rawLiteral = "\"${match.groupValues[1]}\""
            val decoded = runCatching { json.decodeFromString<String>(rawLiteral) }.getOrNull()
            if (!decoded.isNullOrBlank()) {
                val root = runCatching { json.parseToJsonElement(decoded).asObjectOrNull() }.getOrNull()
                val mediaObj = root?.get("gql_data").asObjectOrNull()?.get("shortcode_media").asObjectOrNull()
                    ?: root?.get("shortcode_media").asObjectOrNull()
                if (mediaObj != null) {
                    parseShortcodeMedia(mediaObj, canonicalUrl, headers)?.let { return ExtractionResult.Success(it) }
                }
            }
        }

        // 2) Try window.__additionalDataLoaded('extra', {...}) payload.
        additionalDataRegex.find(html)?.let { match ->
            val root = runCatching { json.parseToJsonElement(match.groupValues[1]).asObjectOrNull() }.getOrNull()
            val mediaObj = root?.get("graphql").asObjectOrNull()?.get("shortcode_media").asObjectOrNull()
                ?: root?.get("shortcode_media").asObjectOrNull()
            if (mediaObj != null) {
                parseShortcodeMedia(mediaObj, canonicalUrl, headers)?.let { return ExtractionResult.Success(it) }
            }
            val firstItem = root?.get("items").asArrayOrNull()?.firstOrNull().asObjectOrNull()
            if (firstItem != null) {
                parseApiMediaItem(firstItem, canonicalUrl, headers)?.let { return ExtractionResult.Success(it) }
            }
        }

        // 3) Try <script type="application/json" data-sjs> hydration payloads.
        dataSjsRegex.findAll(html).forEach { match ->
            val element = runCatching { json.parseToJsonElement(match.groupValues[1].trim()) }.getOrNull()
                ?: return@forEach
            findObjectByKey(element, "xdt_shortcode_media")?.let { mediaObj ->
                parseShortcodeMedia(mediaObj, canonicalUrl, headers)?.let { return ExtractionResult.Success(it) }
            }
            findObjectByKey(element, "shortcode_media")?.let { mediaObj ->
                parseShortcodeMedia(mediaObj, canonicalUrl, headers)?.let { return ExtractionResult.Success(it) }
            }
            findArrayItemWithCarousel(element)?.let { itemObj ->
                parseApiMediaItem(itemObj, canonicalUrl, headers)?.let { return ExtractionResult.Success(it) }
            }
        }

        // 4) Fallback to direct video/image elements inside embed HTML if clearly CDN-hosted.
        val metaTags = HtmlParseUtils.extractMetaTags(html)
        val ogVideo = metaTags["og:video:secure_url"] ?: metaTags["og:video"]
        val ogImage = metaTags["og:image"]
        val ogTitle = metaTags["og:title"] ?: "Instagram post"
        val fallbackMediaUrl = ogVideo?.takeIf(::isInstagramCdnUrl) ?: ogImage?.takeIf(::isInstagramCdnUrl)
        if (fallbackMediaUrl != null) {
            val isVideo = fallbackMediaUrl == ogVideo
            val item = MediaItem(
                id = canonicalUrl.trimEnd('/').substringAfterLast('/'),
                index = 0,
                mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
                title = ogTitle,
                thumbnailUrl = ogImage ?: fallbackMediaUrl,
                directMediaUrl = fallbackMediaUrl,
                requestHeaders = headers,
                extractionEngine = ExtractionEngine.DIRECT_HTTP,
                supportedPresets = if (isVideo) listOf(DownloadPreset.VIDEO_BEST) else listOf(DownloadPreset.IMAGE_ORIGINAL),
                mimeTypeHint = if (isVideo) "video/mp4" else "image/jpeg",
            )
            return ExtractionResult.Success(
                MediaPreview(
                    platform = Platform.INSTAGRAM,
                    sourceUrl = canonicalUrl,
                    canonicalUrl = canonicalUrl,
                    title = ogTitle,
                    thumbnailUrl = item.thumbnailUrl,
                    thumbnailHeaders = headers,
                    mediaType = item.mediaType,
                    items = listOf(item),
                ),
            )
        }

        if (lowerHtml.contains("loginform") || lowerHtml.contains("/accounts/login/")) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.LOGIN_REQUIRED,
                    message = "Instagram requires a login to view this post. Import cookies.txt in Settings to try again.",
                    suggestCookies = true,
                    suggestEngineUpdate = false,
                ),
            )
        }

        return ExtractionResult.Failure(
            ExtractionErrorMapper.schemaDrift(
                platform = Platform.INSTAGRAM,
                message = "Couldn't extract media from this Instagram embed page. Try importing cookies.txt or updating the engine.",
                details = "No shortcode_media or CDN media found in embed HTML",
            ),
        )
    }

    private fun parseShortcodeMedia(
        media: JsonObject,
        canonicalUrl: String,
        headers: Map<String, String>,
    ): MediaPreview? {
        val shortcode = media["shortcode"].asStringOrNull()
            ?: media["id"].asStringOrNull()
            ?: canonicalUrl.trimEnd('/').substringAfterLast('/')
        val owner = media["owner"].asObjectOrNull()
        val username = owner?.get("username").asStringOrNull()?.takeIf { it.isNotBlank() }
        val caption = media["edge_media_to_caption"].asObjectOrNull()
            ?.get("edges").asArrayOrNull()
            ?.firstOrNull().asObjectOrNull()
            ?.get("node").asObjectOrNull()
            ?.get("text").asStringOrNull()?.takeIf { it.isNotBlank() }
        val title = caption?.lines()?.firstOrNull()?.take(140)
            ?: username?.let { "Instagram post by @$it" }
            ?: "Instagram post"

        val sidecarEdges = media["edge_sidecar_to_children"].asObjectOrNull()?.get("edges").asArrayOrNull()
        val items = mutableListOf<MediaItem>()

        if (sidecarEdges != null && sidecarEdges.isNotEmpty()) {
            sidecarEdges.forEachIndexed { idx, edge ->
                val node = edge.asObjectOrNull()?.get("node").asObjectOrNull() ?: return@forEachIndexed
                buildShortcodeItem(node, "${shortcode}_$idx", "$title (${idx + 1})", headers)?.let(items::add)
            }
        } else {
            buildShortcodeItem(media, shortcode, title, headers)?.let(items::add)
        }

        if (items.isEmpty()) return null
        val indexedItems = items.mapIndexed { idx, item -> item.copy(index = idx) }
        val previewType = if (indexedItems.size > 1) MediaType.CAROUSEL else indexedItems.first().mediaType

        return MediaPreview(
            platform = Platform.INSTAGRAM,
            sourceUrl = canonicalUrl,
            canonicalUrl = canonicalUrl,
            title = title,
            author = owner?.get("full_name").asStringOrNull()?.takeIf { it.isNotBlank() } ?: username,
            authorHandle = username?.let { "@$it" },
            thumbnailUrl = indexedItems.firstOrNull()?.thumbnailUrl,
            thumbnailHeaders = headers,
            mediaType = previewType,
            items = indexedItems,
        )
    }

    private fun buildShortcodeItem(
        node: JsonObject,
        id: String,
        title: String,
        headers: Map<String, String>,
    ): MediaItem? {
        val isVideo = node["is_video"].asBooleanOrNull() == true
        val videoUrl = node["video_url"].asStringOrNull()?.takeIf { it.isNotBlank() }
        val displayUrl = node["display_url"].asStringOrNull()?.takeIf { it.isNotBlank() }
        val dims = node["dimensions"].asObjectOrNull()
        val width = dims?.get("width").asIntOrNull()
        val height = dims?.get("height").asIntOrNull()

        return if (isVideo && videoUrl != null) {
            MediaItem(
                id = id,
                mediaType = MediaType.VIDEO,
                title = title,
                thumbnailUrl = displayUrl,
                width = width,
                height = height,
                directMediaUrl = videoUrl,
                requestHeaders = headers,
                extractionEngine = ExtractionEngine.DIRECT_HTTP,
                supportedPresets = listOf(DownloadPreset.VIDEO_BEST),
                mimeTypeHint = "video/mp4",
            )
        } else if (displayUrl != null) {
            MediaItem(
                id = id,
                mediaType = MediaType.IMAGE,
                title = title,
                thumbnailUrl = displayUrl,
                width = width,
                height = height,
                directMediaUrl = displayUrl,
                requestHeaders = headers,
                extractionEngine = ExtractionEngine.DIRECT_HTTP,
                supportedPresets = listOf(DownloadPreset.IMAGE_ORIGINAL),
                mimeTypeHint = "image/jpeg",
            )
        } else {
            null
        }
    }

    private fun parseApiMediaItem(
        media: JsonObject,
        canonicalUrl: String,
        headers: Map<String, String>,
    ): MediaPreview? {
        val id = media["code"].asStringOrNull()
            ?: media["id"].asStringOrNull()
            ?: canonicalUrl.trimEnd('/').substringAfterLast('/')
        val userObj = media["user"].asObjectOrNull()
        val username = userObj?.get("username").asStringOrNull()?.takeIf { it.isNotBlank() }
        val caption = media["caption"].asObjectOrNull()?.get("text").asStringOrNull()?.takeIf { it.isNotBlank() }
        val title = caption?.lines()?.firstOrNull()?.take(140)
            ?: username?.let { "Instagram post by @$it" }
            ?: "Instagram post"

        val carousel = media["carousel_media"].asArrayOrNull()
        val items = mutableListOf<MediaItem>()
        if (carousel != null && carousel.isNotEmpty()) {
            carousel.forEachIndexed { idx, entry ->
                val node = entry.asObjectOrNull() ?: return@forEachIndexed
                buildApiSlideItem(node, "${id}_$idx", "$title (${idx + 1})", headers)?.let(items::add)
            }
        } else {
            buildApiSlideItem(media, id, title, headers)?.let(items::add)
        }

        if (items.isEmpty()) return null
        val indexed = items.mapIndexed { idx, item -> item.copy(index = idx) }
        return MediaPreview(
            platform = Platform.INSTAGRAM,
            sourceUrl = canonicalUrl,
            canonicalUrl = canonicalUrl,
            title = title,
            author = userObj?.get("full_name").asStringOrNull()?.takeIf { it.isNotBlank() } ?: username,
            authorHandle = username?.let { "@$it" },
            thumbnailUrl = indexed.firstOrNull()?.thumbnailUrl,
            thumbnailHeaders = headers,
            mediaType = if (indexed.size > 1) MediaType.CAROUSEL else indexed.first().mediaType,
            items = indexed,
        )
    }

    private fun buildApiSlideItem(
        node: JsonObject,
        id: String,
        title: String,
        headers: Map<String, String>,
    ): MediaItem? {
        val bestVideo = node["video_versions"].asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull() }
            ?.maxByOrNull { (it["width"].asIntOrNull() ?: 0) * (it["height"].asIntOrNull() ?: 0) }
        val bestImage = node["image_versions2"].asObjectOrNull()?.get("candidates").asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull() }
            ?.maxByOrNull { (it["width"].asIntOrNull() ?: 0) * (it["height"].asIntOrNull() ?: 0) }

        val videoUrl = bestVideo?.get("url").asStringOrNull()?.takeIf { it.isNotBlank() }
        val imageUrl = bestImage?.get("url").asStringOrNull()?.takeIf { it.isNotBlank() }

        return if (videoUrl != null) {
            MediaItem(
                id = id,
                mediaType = MediaType.VIDEO,
                title = title,
                thumbnailUrl = imageUrl,
                width = bestVideo?.get("width").asIntOrNull(),
                height = bestVideo?.get("height").asIntOrNull(),
                directMediaUrl = videoUrl,
                requestHeaders = headers,
                extractionEngine = ExtractionEngine.DIRECT_HTTP,
                supportedPresets = listOf(DownloadPreset.VIDEO_BEST),
                mimeTypeHint = "video/mp4",
            )
        } else if (imageUrl != null) {
            MediaItem(
                id = id,
                mediaType = MediaType.IMAGE,
                title = title,
                thumbnailUrl = imageUrl,
                width = bestImage?.get("width").asIntOrNull(),
                height = bestImage?.get("height").asIntOrNull(),
                directMediaUrl = imageUrl,
                requestHeaders = headers,
                extractionEngine = ExtractionEngine.DIRECT_HTTP,
                supportedPresets = listOf(DownloadPreset.IMAGE_ORIGINAL),
                mimeTypeHint = "image/jpeg",
            )
        } else {
            null
        }
    }

    private fun previewFromYtDlp(
        metadata: YtDlpVideoMetadata,
        canonicalUrl: String,
        fallbackId: String?,
    ): ExtractionResult {
        val headers = defaultMediaHeaders() + metadata.httpHeaders
        val title = metadata.title?.takeIf { it.isNotBlank() } ?: "Instagram post"
        val author = metadata.uploader?.takeIf { it.isNotBlank() } ?: metadata.channel?.takeIf { it.isNotBlank() }
        val handle = metadata.uploaderId?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("@")) it else "@$it" }

        if (metadata.entries.isNotEmpty()) {
            val items = metadata.entries.mapIndexed { idx, entry ->
                val heights = entry.formats.mapNotNull { it.height }.filter { it > 0 }.distinct().sortedDescending()
                MediaItem(
                    id = entry.id ?: "${fallbackId ?: "ig"}_$idx",
                    index = idx,
                    mediaType = MediaType.VIDEO,
                    title = entry.title?.takeIf { it.isNotBlank() } ?: "$title (${idx + 1})",
                    thumbnailUrl = entry.thumbnail ?: metadata.thumbnail,
                    durationSeconds = entry.durationSeconds,
                    directMediaUrl = entry.directUrl,
                    requestHeaders = headers + entry.httpHeaders,
                    extractionEngine = ExtractionEngine.YTDLP,
                    supportedPresets = listOf(DownloadPreset.VIDEO_BEST, DownloadPreset.AUDIO_M4A, DownloadPreset.AUDIO_MP3),
                    availableHeights = heights,
                    ytDlpPlaylistIndex = idx + 1,
                )
            }
            return ExtractionResult.Success(
                MediaPreview(
                    platform = Platform.INSTAGRAM,
                    sourceUrl = canonicalUrl,
                    canonicalUrl = metadata.webpageUrl?.takeIf { it.isNotBlank() } ?: canonicalUrl,
                    title = title,
                    author = author,
                    authorHandle = handle,
                    thumbnailUrl = metadata.thumbnail ?: items.firstOrNull()?.thumbnailUrl,
                    thumbnailHeaders = headers,
                    mediaType = if (items.size > 1) MediaType.CAROUSEL else MediaType.VIDEO,
                    items = items,
                ),
            )
        }

        val heights = metadata.formats
            .filter { !it.vcodec.isNullOrBlank() && it.vcodec != "none" }
            .mapNotNull { it.height }
            .filter { it > 0 }
            .distinct()
            .sortedDescending()
        val maxHeight = heights.firstOrNull()
        val presets = buildList {
            add(DownloadPreset.VIDEO_BEST)
            if (maxHeight == null || maxHeight >= 1080) add(DownloadPreset.VIDEO_1080P)
            if (maxHeight == null || maxHeight >= 720) add(DownloadPreset.VIDEO_720P)
            if (maxHeight == null || maxHeight >= 480) add(DownloadPreset.VIDEO_480P)
            add(DownloadPreset.AUDIO_M4A)
            add(DownloadPreset.AUDIO_MP3)
        }

        val item = MediaItem(
            id = metadata.id ?: fallbackId ?: canonicalUrl.hashCode().toString(),
            index = 0,
            mediaType = MediaType.VIDEO,
            title = title,
            thumbnailUrl = metadata.thumbnail,
            durationSeconds = metadata.durationSeconds,
            height = maxHeight,
            requestHeaders = headers,
            extractionEngine = ExtractionEngine.YTDLP,
            supportedPresets = presets,
            availableHeights = heights,
        )
        return ExtractionResult.Success(
            MediaPreview(
                platform = Platform.INSTAGRAM,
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
            ),
        )
    }

    private fun findObjectByKey(element: JsonElement, targetKey: String): JsonObject? {
        when (element) {
            is JsonObject -> {
                val direct = element[targetKey]
                if (direct is JsonObject) return direct
                element.values.forEach { child ->
                    findObjectByKey(child, targetKey)?.let { return it }
                }
            }
            is JsonArray -> {
                element.forEach { child ->
                    findObjectByKey(child, targetKey)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    private fun findArrayItemWithCarousel(element: JsonElement): JsonObject? {
        when (element) {
            is JsonObject -> {
                if (element.containsKey("carousel_media") || element.containsKey("image_versions2") || element.containsKey("video_versions")) {
                    return element
                }
                element.values.forEach { child ->
                    findArrayItemWithCarousel(child)?.let { return it }
                }
            }
            is JsonArray -> {
                element.forEach { child ->
                    findArrayItemWithCarousel(child)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    private fun isInstagramCdnUrl(url: String): Boolean =
        url.contains("cdninstagram.com", ignoreCase = true) || url.contains("fbcdn.net", ignoreCase = true)

    private fun defaultMediaHeaders(): Map<String, String> = mapOf(
        "User-Agent" to DESKTOP_USER_AGENT,
        "Referer" to INSTAGRAM_REFERER,
    )

    companion object {
        internal const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        internal const val INSTAGRAM_REFERER = "https://www.instagram.com/"

        private val contextJsonRegex = Regex(
            """"contextJSON"\s*:\s*"((?:\\.|[^"\\])*)"""",
        )
        private val additionalDataRegex = Regex(
            """window\.__additionalDataLoaded\(\s*['"][^'"]+['"]\s*,\s*(\{.*?\})\s*\)\s*;""",
            setOf(RegexOption.DOT_MATCHES_ALL),
        )
        private val dataSjsRegex = Regex(
            """<script[^>]*type=["']application/json["'][^>]*data-sjs[^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val json = Json { ignoreUnknownKeys = true }
        private val TERMINAL_ERROR_CODES = setOf(
            ExtractionErrorCode.PRIVATE,
            ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
        )
    }
}
