package com.meloder.app.extraction.x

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
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.math.floor

class XExtractor(
    private val ytDlpRunner: YtDlpRunner,
    private val okHttpClient: OkHttpClient,
) : PlatformExtractor {

    override val platform: Platform = Platform.X

    override fun canHandle(url: String): Boolean {
        val match = UrlNormalizer.matchCanonicalUrl(url) ?: return false
        return match.platform == Platform.X && !match.isUnsupported && match.mediaHint != UrlMediaHint.UNKNOWN
    }

    override suspend fun resolveMedia(
        url: String,
        cookieFile: File?,
    ): ExtractionResult {
        val match = UrlNormalizer.matchCanonicalUrl(url)
        if (match == null || match.platform != Platform.X) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("This isn't a recognized X (Twitter) link.", url),
            )
        }
        if (match.isUnsupported) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("X Spaces and live broadcasts aren't supported yet."),
            )
        }
        val tweetId = match.contentId
        if (tweetId.isNullOrBlank()) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("Short t.co links must be resolved before extraction."),
            )
        }

        val syndicationResult = fetchSyndication(tweetId, match.canonicalUrl)
        if (syndicationResult is SyndicationOutcome.Success) {
            return ExtractionResult.Success(syndicationResult.preview)
        }
        if (syndicationResult is SyndicationOutcome.DeletedTombstone) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
                    message = "This X post was deleted or is no longer available.",
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                ),
            )
        }

        // Syndication returns 404/empty for NSFW/age-gated tweets — fall back to yt-dlp (uses x.com cookies when provided).
        val ytDlpResult = ytDlpRunner.fetchMetadata(
            url = match.canonicalUrl,
            platform = Platform.X,
            cookieFile = cookieFile,
        )
        if (ytDlpResult.isSuccess) {
            val preview = previewFromYtDlp(ytDlpResult.getOrThrow(), match.canonicalUrl, tweetId)
            return ExtractionResult.Success(preview)
        }

        val ytDlpErr = ytDlpResult.exceptionOrNull()?.let {
            ExtractionErrorMapper.fromYtDlpError(Platform.X, it, it.message)
        }

        if (syndicationResult is SyndicationOutcome.NotFoundOrRestricted && cookieFile == null) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.AGE_OR_NSFW_GATED,
                    message = "This X post may be age-restricted, sensitive (NSFW), or deleted. Import x.com cookies (auth_token & ct0) in Settings to try again.",
                    technicalDetails = ytDlpErr?.technicalDetails ?: "Syndication HTTP 404/empty",
                    suggestCookies = true,
                    suggestEngineUpdate = false,
                ),
            )
        }

        return ExtractionResult.Failure(
            ytDlpErr ?: when (syndicationResult) {
                is SyndicationOutcome.Failed -> syndicationResult.error
                else -> ExtractionErrorMapper.unsupported("No downloadable media found in this X post.")
            },
        )
    }

    private suspend fun fetchSyndication(tweetId: String, canonicalUrl: String): SyndicationOutcome =
        withContext(Dispatchers.IO) {
            val token = computeSyndicationToken(tweetId)
            val endpoint = "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&token=$token"
            val request = Request.Builder()
                .url(endpoint)
                .get()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept", "application/json")
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val body = HtmlParseUtils.readBoundedBody(response)
                    if (response.code == 404 || (response.isSuccessful && body.isBlank())) {
                        return@withContext SyndicationOutcome.NotFoundOrRestricted
                    }
                    if (!response.isSuccessful) {
                        return@withContext SyndicationOutcome.Failed(
                            ExtractionErrorMapper.fromHttpStatus(Platform.X, response.code, body),
                        )
                    }
                    when (val parsed = parseSyndicationJson(body, canonicalUrl)) {
                        is ExtractionResult.Success -> SyndicationOutcome.Success(parsed.preview)
                        is ExtractionResult.Failure -> when (parsed.error.code) {
                            ExtractionErrorCode.DELETED_OR_UNAVAILABLE -> SyndicationOutcome.DeletedTombstone
                            ExtractionErrorCode.AGE_OR_NSFW_GATED -> SyndicationOutcome.NotFoundOrRestricted
                            else -> SyndicationOutcome.Failed(parsed.error)
                        }
                    }
                }
            } catch (e: IOException) {
                SyndicationOutcome.Failed(ExtractionErrorMapper.fromNetworkException(Platform.X, e))
            }
        }

    internal fun parseSyndicationJson(jsonBody: String, canonicalUrl: String): ExtractionResult {
        val root = try {
            json.parseToJsonElement(jsonBody.trim()).asObjectOrNull()
                ?: return ExtractionResult.Failure(
                    ExtractionErrorMapper.schemaDrift(
                        platform = Platform.X,
                        message = "Couldn't read X post metadata.",
                        details = "Expected JSON object root",
                    ),
                )
        } catch (e: Exception) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.schemaDrift(
                    platform = Platform.X,
                    message = "Couldn't read X post metadata.",
                    details = e.message,
                ),
            )
        }

        if (root.isEmpty()) {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.AGE_OR_NSFW_GATED,
                    message = "This X post is restricted or unavailable anonymously.",
                    suggestCookies = true,
                    suggestEngineUpdate = false,
                ),
            )
        }

        val typename = root["__typename"].asStringOrNull()
        if (typename == "TweetTombstone") {
            return ExtractionResult.Failure(
                ExtractionError(
                    code = ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
                    message = "This X post was deleted or is no longer available.",
                    suggestCookies = false,
                    suggestEngineUpdate = false,
                ),
            )
        }

        val id = root["id_str"].asStringOrNull()
            ?: canonicalUrl.substringAfterLast('/').ifBlank { "x" }
        val text = root["text"].asStringOrNull()?.takeIf { it.isNotBlank() }
        val userObj = root["user"].asObjectOrNull()
        val authorName = userObj?.get("name").asStringOrNull()?.takeIf { it.isNotBlank() }
        val screenName = userObj?.get("screen_name").asStringOrNull()?.takeIf { it.isNotBlank() }
        val title = text?.lines()?.firstOrNull()?.take(140)
            ?: screenName?.let { "Post by @$it" }
            ?: "X post"

        val items = mutableListOf<MediaItem>()
        val mediaDetails = root["mediaDetails"].asArrayOrNull()

        if (mediaDetails != null && mediaDetails.isNotEmpty()) {
            mediaDetails.forEachIndexed { idx, entry ->
                val obj = entry.asObjectOrNull() ?: return@forEachIndexed
                parseMediaDetailItem(obj, "${id}_$idx", title, mediaDetails.size, idx)?.let(items::add)
            }
        } else {
            // Fallback shortcut fields in certain syndication payloads.
            root["photos"].asArrayOrNull()?.forEachIndexed { idx, entry ->
                val photoUrl = entry.asObjectOrNull()?.get("url").asStringOrNull() ?: return@forEachIndexed
                val origUrl = upgradeImageToOrig(photoUrl)
                items += MediaItem(
                    id = "${id}_photo_$idx",
                    index = items.size,
                    mediaType = MediaType.IMAGE,
                    title = "$title (${idx + 1})",
                    thumbnailUrl = origUrl,
                    directMediaUrl = origUrl,
                    extractionEngine = ExtractionEngine.DIRECT_HTTP,
                    supportedPresets = listOf(DownloadPreset.IMAGE_ORIGINAL),
                    mimeTypeHint = inferImageMime(origUrl),
                )
            }
        }

        if (items.isEmpty()) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("No downloadable images, videos, or GIFs were found in this X post."),
            )
        }

        val indexedItems = items.mapIndexed { idx, item -> item.copy(index = idx) }
        val previewType = if (indexedItems.size > 1) MediaType.CAROUSEL else indexedItems.first().mediaType

        return ExtractionResult.Success(
            MediaPreview(
                platform = Platform.X,
                sourceUrl = canonicalUrl,
                canonicalUrl = canonicalUrl,
                title = title,
                author = authorName ?: screenName,
                authorHandle = screenName?.let { "@$it" },
                thumbnailUrl = indexedItems.firstOrNull()?.thumbnailUrl,
                mediaType = previewType,
                durationSeconds = indexedItems.firstOrNull()?.durationSeconds,
                items = indexedItems,
            ),
        )
    }

    private fun parseMediaDetailItem(
        obj: JsonObject,
        id: String,
        baseTitle: String,
        totalCount: Int,
        idx: Int,
    ): MediaItem? {
        val type = obj["type"].asStringOrNull() ?: return null
        val itemTitle = if (totalCount > 1) "$baseTitle (${idx + 1})" else baseTitle
        val thumbUrl = obj["media_url_https"].asStringOrNull()
        val originalInfo = obj["original_info"].asObjectOrNull()
        val width = originalInfo?.get("width").asIntOrNull()
        val height = originalInfo?.get("height").asIntOrNull()

        return when (type) {
            "photo" -> {
                val origUrl = thumbUrl?.let(::upgradeImageToOrig) ?: return null
                MediaItem(
                    id = id,
                    mediaType = MediaType.IMAGE,
                    title = itemTitle,
                    thumbnailUrl = origUrl,
                    width = width,
                    height = height,
                    directMediaUrl = origUrl,
                    extractionEngine = ExtractionEngine.DIRECT_HTTP,
                    supportedPresets = listOf(DownloadPreset.IMAGE_ORIGINAL),
                    mimeTypeHint = inferImageMime(origUrl),
                )
            }

            "animated_gif" -> {
                val mp4Url = selectBestMp4Variant(obj["video_info"].asObjectOrNull())?.url ?: return null
                MediaItem(
                    id = id,
                    mediaType = MediaType.GIF,
                    title = itemTitle,
                    thumbnailUrl = thumbUrl,
                    width = width,
                    height = height,
                    directMediaUrl = mp4Url,
                    extractionEngine = ExtractionEngine.DIRECT_HTTP,
                    supportedPresets = listOf(DownloadPreset.GIF_CONVERT, DownloadPreset.GIF_MP4),
                    mimeTypeHint = "video/mp4",
                )
            }

            "video" -> {
                val videoInfo = obj["video_info"].asObjectOrNull()
                val durationSeconds = videoInfo?.get("duration_millis").asLongOrNull()?.let { it / 1000L }
                val mp4Variants = extractMp4Variants(videoInfo)
                val best = mp4Variants.maxByOrNull { it.bitrate } ?: return null
                val heights = mp4Variants.mapNotNull { extractHeightFromVariantUrl(it.url) }
                    .distinct()
                    .sortedDescending()
                val mediaType = if (isAnimatedGifUrl(best.url)) MediaType.GIF else MediaType.VIDEO
                val presets = if (mediaType == MediaType.GIF) {
                    listOf(DownloadPreset.GIF_CONVERT, DownloadPreset.GIF_MP4)
                } else {
                    listOf(DownloadPreset.VIDEO_BEST)
                }
                MediaItem(
                    id = id,
                    mediaType = mediaType,
                    title = itemTitle,
                    thumbnailUrl = thumbUrl,
                    durationSeconds = durationSeconds,
                    width = width,
                    height = height ?: heights.firstOrNull(),
                    directMediaUrl = best.url,
                    extractionEngine = ExtractionEngine.DIRECT_HTTP,
                    supportedPresets = presets,
                    availableHeights = heights,
                    mimeTypeHint = "video/mp4",
                )
            }

            else -> null
        }
    }

    private fun previewFromYtDlp(
        metadata: YtDlpVideoMetadata,
        canonicalUrl: String,
        tweetId: String,
    ): MediaPreview {
        val title = metadata.title?.takeIf { it.isNotBlank() } ?: "X post"
        val author = metadata.uploader?.takeIf { it.isNotBlank() } ?: metadata.channel?.takeIf { it.isNotBlank() }
        val handle = metadata.uploaderId?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("@")) it else "@$it" }

        if (metadata.entries.isNotEmpty()) {
            val items = metadata.entries.mapIndexed { idx, entry ->
                val isGif = entry.formats.any { it.url?.let(::isAnimatedGifUrl) == true } ||
                    entry.directUrl?.let(::isAnimatedGifUrl) == true
                val heights = entry.formats.mapNotNull { it.height }.filter { it > 0 }.distinct().sortedDescending()
                MediaItem(
                    id = entry.id ?: "${tweetId}_$idx",
                    index = idx,
                    mediaType = if (isGif) MediaType.GIF else MediaType.VIDEO,
                    title = entry.title?.takeIf { it.isNotBlank() } ?: "$title (${idx + 1})",
                    thumbnailUrl = entry.thumbnail ?: metadata.thumbnail,
                    durationSeconds = entry.durationSeconds,
                    requestHeaders = metadata.httpHeaders + entry.httpHeaders,
                    extractionEngine = ExtractionEngine.YTDLP,
                    supportedPresets = if (isGif) {
                        listOf(DownloadPreset.GIF_CONVERT, DownloadPreset.GIF_MP4)
                    } else {
                        listOf(DownloadPreset.VIDEO_BEST, DownloadPreset.AUDIO_M4A, DownloadPreset.AUDIO_MP3)
                    },
                    availableHeights = heights,
                    ytDlpPlaylistIndex = idx + 1,
                )
            }
            return MediaPreview(
                platform = Platform.X,
                sourceUrl = canonicalUrl,
                canonicalUrl = metadata.webpageUrl?.takeIf { it.isNotBlank() } ?: canonicalUrl,
                title = title,
                author = author,
                authorHandle = handle,
                thumbnailUrl = metadata.thumbnail ?: items.firstOrNull()?.thumbnailUrl,
                thumbnailHeaders = metadata.httpHeaders,
                mediaType = if (items.size > 1) MediaType.CAROUSEL else items.first().mediaType,
                items = items,
            )
        }

        val isGif = metadata.formats.any { it.url?.let(::isAnimatedGifUrl) == true } ||
            metadata.directUrl?.let(::isAnimatedGifUrl) == true
        val heights = metadata.formats
            .filter { !it.vcodec.isNullOrBlank() && it.vcodec != "none" }
            .mapNotNull { it.height }
            .filter { it > 0 }
            .distinct()
            .sortedDescending()
        val maxHeight = heights.firstOrNull()
        val presets = if (isGif) {
            listOf(DownloadPreset.GIF_CONVERT, DownloadPreset.GIF_MP4)
        } else {
            buildList {
                add(DownloadPreset.VIDEO_BEST)
                if (maxHeight == null || maxHeight >= 1080) add(DownloadPreset.VIDEO_1080P)
                if (maxHeight == null || maxHeight >= 720) add(DownloadPreset.VIDEO_720P)
                if (maxHeight == null || maxHeight >= 480) add(DownloadPreset.VIDEO_480P)
                add(DownloadPreset.AUDIO_M4A)
                add(DownloadPreset.AUDIO_MP3)
            }
        }
        val mediaType = if (isGif) MediaType.GIF else MediaType.VIDEO
        val item = MediaItem(
            id = metadata.id ?: tweetId,
            index = 0,
            mediaType = mediaType,
            title = title,
            thumbnailUrl = metadata.thumbnail,
            durationSeconds = metadata.durationSeconds,
            height = maxHeight,
            requestHeaders = metadata.httpHeaders,
            extractionEngine = ExtractionEngine.YTDLP,
            supportedPresets = presets,
            availableHeights = heights,
        )
        return MediaPreview(
            platform = Platform.X,
            sourceUrl = canonicalUrl,
            canonicalUrl = metadata.webpageUrl?.takeIf { it.isNotBlank() } ?: canonicalUrl,
            title = title,
            author = author,
            authorHandle = handle,
            thumbnailUrl = metadata.thumbnail,
            thumbnailHeaders = metadata.httpHeaders,
            mediaType = mediaType,
            durationSeconds = metadata.durationSeconds,
            items = listOf(item),
        )
    }

    private fun extractMp4Variants(videoInfo: JsonObject?): List<Mp4Variant> {
        val variants = videoInfo?.get("variants").asArrayOrNull() ?: return emptyList()
        return variants.mapNotNull { entry ->
            val obj = entry.asObjectOrNull() ?: return@mapNotNull null
            val contentType = obj["content_type"].asStringOrNull()
            val url = obj["url"].asStringOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (contentType != "video/mp4") return@mapNotNull null
            val bitrate = obj["bitrate"].asLongOrNull() ?: 0L
            Mp4Variant(url = url, bitrate = bitrate)
        }
    }

    private fun selectBestMp4Variant(videoInfo: JsonObject?): Mp4Variant? =
        extractMp4Variants(videoInfo).maxByOrNull { it.bitrate }

    private fun extractHeightFromVariantUrl(url: String): Int? =
        resolutionPathRegex.find(url)?.groupValues?.get(2)?.toIntOrNull()

    internal fun upgradeImageToOrig(rawUrl: String): String {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return rawUrl
        if (!parsed.host.contains("pbs.twimg.com", ignoreCase = true)) return rawUrl
        val existingFormat = parsed.queryParameter("format")?.lowercase()
        val ext = when {
            existingFormat in setOf("jpg", "jpeg", "png", "webp") -> existingFormat!!
            parsed.encodedPath.endsWith(".png", ignoreCase = true) -> "png"
            parsed.encodedPath.endsWith(".webp", ignoreCase = true) -> "webp"
            else -> "jpg"
        }
        val pathWithoutExt = parsed.encodedPath.replace(Regex("""\.(jpg|jpeg|png|webp)$""", RegexOption.IGNORE_CASE), "")
        return parsed.newBuilder()
            .encodedPath(pathWithoutExt)
            .query(null)
            .addQueryParameter("format", ext)
            .addQueryParameter("name", "orig")
            .build()
            .toString()
    }

    internal fun isAnimatedGifUrl(url: String): Boolean =
        url.contains("video.twimg.com/tweet_video/", ignoreCase = true)

    /**
     * Replicates JS: `((Number(id) / 1e15) * Math.PI).toString(36).replace(/(0+|\.)/g, '')`
     */
    internal fun computeSyndicationToken(tweetId: String): String {
        val numeric = tweetId.toDoubleOrNull() ?: return "1"
        val value = (numeric / 1e15) * Math.PI
        if (!value.isFinite() || value == 0.0) return "1"
        val base36 = doubleToBase36(value)
        return base36.replace(Regex("[0.]"), "").ifEmpty { "1" }
    }

    internal fun doubleToBase36(input: Double): String {
        require(input.isFinite() && input >= 0.0)
        if (input == 0.0) return "0"

        val digits = "0123456789abcdefghijklmnopqrstuvwxyz"
        val thirtySix = BigDecimal.valueOf(36L)
        val half = BigDecimal("0.5")
        val exact = BigDecimal(input)
        val halfUlp = BigDecimal(Math.ulp(input)).multiply(half)

        val intPart = floor(input)
        val intBig = BigDecimal(intPart).toBigInteger()
        var frac = exact.subtract(BigDecimal(intBig))
        var delta = halfUlp

        val fracDigits = StringBuilder()
        var safety = 0
        while (frac.compareTo(delta) >= 0 && BigDecimal.ONE.subtract(frac).compareTo(delta) > 0 && safety < 24) {
            frac = frac.multiply(thirtySix)
            delta = delta.multiply(thirtySix)
            val d = frac.toInt().coerceIn(0, 35)
            fracDigits.append(digits[d])
            frac = frac.subtract(BigDecimal.valueOf(d.toLong()))
            safety++
        }

        // Round up if remaining fraction >= 0.5
        var carry = frac.compareTo(half) >= 0
        val fracChars = fracDigits.toString().toCharArray()
        for (i in fracChars.indices.reversed()) {
            if (!carry) break
            val v = digits.indexOf(fracChars[i]) + 1
            if (v >= 36) {
                fracChars[i] = '0'
                carry = true
            } else {
                fracChars[i] = digits[v]
                carry = false
            }
        }
        val finalInt = if (carry) intBig.add(BigInteger.ONE) else intBig
        val finalFrac = String(fracChars).trimEnd('0')
        return if (finalFrac.isEmpty()) {
            finalInt.toString(36)
        } else {
            "${finalInt.toString(36)}.$finalFrac"
        }
    }

    private fun inferImageMime(url: String): String = when {
        url.contains("format=png", ignoreCase = true) || url.contains(".png", ignoreCase = true) -> "image/png"
        url.contains("format=webp", ignoreCase = true) || url.contains(".webp", ignoreCase = true) -> "image/webp"
        else -> "image/jpeg"
    }

    private data class Mp4Variant(val url: String, val bitrate: Long)

    private sealed interface SyndicationOutcome {
        data class Success(val preview: MediaPreview) : SyndicationOutcome
        data object DeletedTombstone : SyndicationOutcome
        data object NotFoundOrRestricted : SyndicationOutcome
        data class Failed(val error: ExtractionError) : SyndicationOutcome
    }

    companion object {
        internal const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val resolutionPathRegex = Regex("""/vid/(?:[^/]+/)?(\d+)x(\d+)/""")
        private val json = Json { ignoreUnknownKeys = true }
    }
}
