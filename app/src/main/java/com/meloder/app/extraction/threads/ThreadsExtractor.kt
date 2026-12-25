package com.meloder.app.extraction.threads

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionError
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionEngine
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaItem
import com.meloder.app.domain.model.MediaPreview
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import com.meloder.app.extraction.ExtractionErrorMapper
import com.meloder.app.extraction.HtmlParseUtils
import com.meloder.app.extraction.PlatformExtractor
import com.meloder.app.extraction.UrlNormalizer
import com.meloder.app.extraction.asArrayOrNull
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

/**
 * Best-effort native extractor for publicly accessible Threads posts (`threads.net` normalized to `threads.com`).
 * Threads has no built-in yt-dlp extractor and does not support cookie authentication in Meloder.
 */
class ThreadsExtractor(
    private val okHttpClient: OkHttpClient,
) : PlatformExtractor {

    override val platform: Platform = Platform.THREADS

    override fun canHandle(url: String): Boolean {
        val match = UrlNormalizer.matchCanonicalUrl(url) ?: return false
        return match.platform == Platform.THREADS && !match.isUnsupported
    }

    override suspend fun resolveMedia(
        url: String,
        cookieFile: File?,
    ): ExtractionResult = withContext(Dispatchers.IO) {
        val match = UrlNormalizer.matchCanonicalUrl(url)
        if (match == null || match.platform != Platform.THREADS) {
            return@withContext ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("This isn't a recognized Threads post link.", url),
            )
        }
        val canonicalUrl = match.canonicalUrl
        val targetCode = match.contentId

        var lastFailure: ExtractionError? = null
        // Try crawler UAs to obtain SSR data-sjs JSON payload from Meta's link-preview renderer.
        for (userAgent in CRAWLER_USER_AGENTS) {
            val request = Request.Builder()
                .url(canonicalUrl)
                .get()
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val body = HtmlParseUtils.readBoundedBody(response)
                    if (!response.isSuccessful) {
                        val httpError = ExtractionErrorMapper.fromHttpStatus(Platform.THREADS, response.code, body)
                        lastFailure = httpError
                        if (response.code == 404 || response.code == 410) {
                            return@withContext ExtractionResult.Failure(httpError)
                        }
                        return@use
                    }
                    when (val parsed = parseHtml(body, canonicalUrl, targetCode)) {
                        is ExtractionResult.Success -> return@withContext parsed
                        is ExtractionResult.Failure -> {
                            lastFailure = parsed.error
                            if (parsed.error.code == ExtractionErrorCode.DELETED_OR_UNAVAILABLE) {
                                return@withContext parsed
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                lastFailure = ExtractionErrorMapper.fromNetworkException(Platform.THREADS, e)
            }
        }

        ExtractionResult.Failure(
            lastFailure ?: ExtractionErrorMapper.schemaDrift(
                platform = Platform.THREADS,
                message = "Couldn't extract public media from Threads. Only public posts are supported best-effort.",
            ),
        )
    }

    internal fun parseHtml(
        html: String,
        canonicalUrl: String,
        targetPostCode: String? = UrlNormalizer.matchCanonicalUrl(canonicalUrl)?.contentId,
    ): ExtractionResult {
        val lowerHtml = html.lowercase()
        if (lowerHtml.contains("sorry, this page isn't available") ||
            lowerHtml.contains("this post isn't available") ||
            lowerHtml.contains("page not found")
        ) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
                    message = "This Threads post was deleted or isn't publicly available.",
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                ),
            )
        }

        // 1) Parse <script type="application/json" data-sjs> (and fallback application/json blocks containing thread_items).
        val posts = mutableListOf<JsonObject>()
        dataSjsRegex.findAll(html).forEach { match ->
            extractCandidatePosts(match.groupValues[1], posts)
        }
        if (posts.isEmpty()) {
            genericJsonScriptRegex.findAll(html).forEach { match ->
                val raw = match.groupValues[1]
                if (raw.contains("thread_items") || raw.contains("carousel_media")) {
                    extractCandidatePosts(raw, posts)
                }
            }
        }

        val chosenPost = posts.firstOrNull { post ->
            targetPostCode != null && post["code"].asStringOrNull() == targetPostCode
        } ?: posts.firstOrNull { post ->
            post.containsKey("carousel_media") || post.containsKey("video_versions") ||
                post.containsKey("giphy_media_info") || post.containsKey("image_versions2")
        }

        if (chosenPost != null) {
            parsePostObject(chosenPost, canonicalUrl)?.let { return ExtractionResult.Success(it) }
        }

        // 2) Fallback to OpenGraph tags when SSR data-sjs omits media payload.
        val metaTags = HtmlParseUtils.extractMetaTags(html)
        val ogVideo = metaTags["og:video:secure_url"] ?: metaTags["og:video"]
        val ogImage = metaTags["og:image"]
        val ogTitle = metaTags["og:description"]?.takeIf { it.isNotBlank() }
            ?: metaTags["og:title"]?.takeIf { it.isNotBlank() }
            ?: "Threads post"

        val validOgVideo = ogVideo?.takeIf(::isThreadsMediaCdnUrl)
        val validOgImage = ogImage?.takeIf(::isThreadsMediaCdnUrl)
        if (validOgVideo != null || validOgImage != null) {
            val isVideo = validOgVideo != null
            val mediaUrl = validOgVideo ?: validOgImage!!
            val item = MediaItem(
                id = targetPostCode ?: canonicalUrl.hashCode().toString(),
                index = 0,
                mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
                title = ogTitle.lines().firstOrNull()?.take(140) ?: "Threads post",
                thumbnailUrl = validOgImage ?: validOgVideo,
                directMediaUrl = mediaUrl,
                requestHeaders = defaultMediaHeaders(),
                extractionEngine = ExtractionEngine.DIRECT_HTTP,
                supportedPresets = if (isVideo) listOf(DownloadPreset.VIDEO_BEST) else listOf(DownloadPreset.IMAGE_ORIGINAL),
                mimeTypeHint = if (isVideo) "video/mp4" else "image/jpeg",
            )
            return ExtractionResult.Success(
                MediaPreview(
                    platform = Platform.THREADS,
                    sourceUrl = canonicalUrl,
                    canonicalUrl = canonicalUrl,
                    title = item.title,
                    thumbnailUrl = item.thumbnailUrl,
                    thumbnailHeaders = defaultMediaHeaders(),
                    mediaType = item.mediaType,
                    items = listOf(item),
                ),
            )
        }

        if (lowerHtml.contains("log in to threads") || lowerHtml.contains("continue with instagram")) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.LOGIN_REQUIRED,
                    message = "Threads required a login for this post. Meloder supports public Threads posts only (best-effort).",
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                ),
            )
        }

        return ExtractionResult.Failure(
            ExtractionError(
                code = ExtractionErrorCode.SCHEMA_DRIFT,
                message = "Couldn't extract media from Threads. Meta may have changed the page format, or the post has no media.",
                technicalDetails = "No usable data-sjs media payload or OpenGraph media found",
                suggestCookies = false,
                suggestEngineUpdate = false,
            ),
        )
    }

    private fun extractCandidatePosts(rawJson: String, out: MutableList<JsonObject>) {
        val root = runCatching { json.parseToJsonElement(rawJson.trim()) }.getOrNull() ?: return
        collectPosts(root, out)
    }

    private fun collectPosts(element: JsonElement, out: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                val threadItems = element["thread_items"] as? JsonArray
                if (threadItems != null) {
                    threadItems.forEach { entry ->
                        val post = (entry as? JsonObject)?.get("post") as? JsonObject
                        if (post != null) out += post
                    }
                }
                if (element.containsKey("code") &&
                    (element.containsKey("carousel_media") ||
                        element.containsKey("video_versions") ||
                        element.containsKey("giphy_media_info") ||
                        element.containsKey("image_versions2"))
                ) {
                    out += element
                }
                element.values.forEach { collectPosts(it, out) }
            }

            is JsonArray -> element.forEach { collectPosts(it, out) }
            else -> Unit
        }
    }

    private fun parsePostObject(post: JsonObject, canonicalUrl: String): MediaPreview? {
        val postCode = post["code"].asStringOrNull()
            ?: post["id"].asStringOrNull()
            ?: canonicalUrl.substringAfterLast('/')
        val userObj = post["user"].asObjectOrNull()
        val username = userObj?.get("username").asStringOrNull()?.takeIf { it.isNotBlank() }
        val fullName = userObj?.get("full_name").asStringOrNull()?.takeIf { it.isNotBlank() }
        val caption = post["caption"].asObjectOrNull()?.get("text").asStringOrNull()?.takeIf { it.isNotBlank() }
        val title = caption?.lines()?.firstOrNull()?.take(140)
            ?: username?.let { "Threads post by @$it" }
            ?: "Threads post"
        val headers = defaultMediaHeaders()

        val carousel = post["carousel_media"] as? JsonArray
        val items = mutableListOf<MediaItem>()
        if (carousel != null && carousel.isNotEmpty()) {
            carousel.forEachIndexed { idx, entry ->
                val slide = entry as? JsonObject ?: return@forEachIndexed
                parseSingleMediaObject(slide, "${postCode}_$idx", "$title (${idx + 1})", headers)?.let(items::add)
            }
        } else {
            parseSingleMediaObject(post, postCode, title, headers)?.let(items::add)
        }

        if (items.isEmpty()) return null
        val indexed = items.mapIndexed { idx, item -> item.copy(index = idx) }
        val previewType = if (indexed.size > 1) MediaType.CAROUSEL else indexed.first().mediaType

        return MediaPreview(
            platform = Platform.THREADS,
            sourceUrl = canonicalUrl,
            canonicalUrl = canonicalUrl,
            title = title,
            author = fullName ?: username,
            authorHandle = username?.let { "@$it" },
            thumbnailUrl = indexed.firstOrNull()?.thumbnailUrl,
            thumbnailHeaders = headers,
            mediaType = previewType,
            items = indexed,
        )
    }

    private fun parseSingleMediaObject(
        node: JsonObject,
        id: String,
        title: String,
        headers: Map<String, String>,
    ): MediaItem? {
        // Priority: video_versions -> giphy_media_info -> image_versions2 (prevents poster image duplication).
        val bestVideo = node["video_versions"].asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull() }
            ?.maxByOrNull { (it["width"].asIntOrNull() ?: 0) * (it["height"].asIntOrNull() ?: 0) }
        val videoUrl = bestVideo?.get("url").asStringOrNull()?.takeIf { it.isNotBlank() }

        val bestImage = node["image_versions2"].asObjectOrNull()?.get("candidates").asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull() }
            ?.maxByOrNull { (it["width"].asIntOrNull() ?: 0) * (it["height"].asIntOrNull() ?: 0) }
        val imageUrl = bestImage?.get("url").asStringOrNull()?.takeIf { it.isNotBlank() }

        if (videoUrl != null) {
            return MediaItem(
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
        }

        val giphyObj = node["giphy_media_info"].asObjectOrNull()
        if (giphyObj != null) {
            val images = giphyObj["images"].asObjectOrNull()
            val original = images?.get("original").asObjectOrNull()
            val fixedHeight = images?.get("fixed_height").asObjectOrNull()
            val mp4Url = original?.get("mp4").asStringOrNull()
                ?: fixedHeight?.get("mp4").asStringOrNull()
            val gifUrl = original?.get("url").asStringOrNull()
                ?: fixedHeight?.get("url").asStringOrNull()
                ?: giphyObj["url"].asStringOrNull()
            val mediaUrl = mp4Url?.takeIf { it.isNotBlank() } ?: gifUrl?.takeIf { it.isNotBlank() }
            if (mediaUrl != null) {
                val isMp4 = mediaUrl.contains(".mp4", ignoreCase = true) || mediaUrl == mp4Url
                return MediaItem(
                    id = id,
                    mediaType = MediaType.GIF,
                    title = title,
                    thumbnailUrl = imageUrl ?: gifUrl,
                    width = original?.get("width").asIntOrNull(),
                    height = original?.get("height").asIntOrNull(),
                    directMediaUrl = mediaUrl,
                    requestHeaders = headers,
                    extractionEngine = ExtractionEngine.DIRECT_HTTP,
                    supportedPresets = if (isMp4) {
                        listOf(DownloadPreset.GIF_CONVERT, DownloadPreset.GIF_MP4)
                    } else {
                        listOf(DownloadPreset.IMAGE_ORIGINAL)
                    },
                    mimeTypeHint = if (isMp4) "video/mp4" else "image/gif",
                )
            }
        }

        if (imageUrl != null) {
            return MediaItem(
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
        }

        return null
    }

    private fun isThreadsMediaCdnUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (lower.contains("static.cdninstagram.com") || lower.contains("threads-logo") || lower.contains("rsrc.php")) {
            return false
        }
        return lower.contains("cdninstagram.com") || lower.contains("fbcdn.net") || lower.contains("giphy.com")
    }

    private fun defaultMediaHeaders(): Map<String, String> = mapOf(
        "User-Agent" to DESKTOP_USER_AGENT,
        "Referer" to "https://www.threads.com/",
    )

    companion object {
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val CRAWLER_USER_AGENTS = listOf(
            "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)",
            "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)",
        )
        private val dataSjsRegex = Regex(
            """<script[^>]*type=["']application/json["'][^>]*data-sjs[^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val genericJsonScriptRegex = Regex(
            """<script[^>]*type=["']application/json["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val json = Json { ignoreUnknownKeys = true }
    }
}
