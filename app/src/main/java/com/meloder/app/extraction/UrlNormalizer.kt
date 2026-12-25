package com.meloder.app.extraction

import com.meloder.app.domain.model.Platform
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object UrlNormalizer {

    private val httpUrlPattern = Regex("""https?://[^\s<>"'\]\)]+""", RegexOption.IGNORE_CASE)
    private val bareKnownHostPattern = Regex(
        """(?<![/@\w])((?:(?:www|m|mobile|music|vm|vt)\.)?(?:youtube\.com|youtu\.be|tiktok\.com|instagram\.com|x\.com|twitter\.com|t\.co|threads\.net|threads\.com)/[^\s<>"'\]\)]+)""",
        RegexOption.IGNORE_CASE,
    )
    private val instagramDeepLinkPattern = Regex(
        """instagram://media\?id=([\d_]+)""",
        RegexOption.IGNORE_CASE,
    )

    private val ytIdPattern = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val digitsPattern = Regex("""^\d+$""")
    private val trailingPunctuation = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'')

    fun extractUrls(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()

        val found = mutableListOf<Pair<Int, String>>()
        val occupiedRanges = mutableListOf<IntRange>()

        httpUrlPattern.findAll(rawText).forEach { match ->
            val cleaned = cleanExtractedToken(match.value)
            if (cleaned.isNotEmpty()) {
                found += match.range.first to cleaned
                occupiedRanges += match.range
            }
        }

        instagramDeepLinkPattern.findAll(rawText).forEach { match ->
            val cleaned = cleanExtractedToken(match.value)
            if (cleaned.isNotEmpty() && occupiedRanges.none { match.range.first in it }) {
                found += match.range.first to cleaned
                occupiedRanges += match.range
            }
        }

        bareKnownHostPattern.findAll(rawText).forEach { match ->
            if (occupiedRanges.none { match.range.first in it }) {
                val cleaned = cleanExtractedToken(match.value)
                if (cleaned.isNotEmpty()) {
                    found += match.range.first to "https://$cleaned"
                    occupiedRanges += match.range
                }
            }
        }

        val seen = linkedSetOf<String>()
        found.sortedBy { it.first }.forEach { (_, candidate) ->
            val normalized = normalize(candidate)?.normalizedUrl ?: candidate
            seen.add(normalized)
        }
        return seen.toList()
    }

    fun normalize(rawUrl: String): NormalizedUrl? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null

        val deepLinkMatch = instagramDeepLinkPattern.matchEntire(trimmed)
        if (deepLinkMatch != null) {
            val mediaId = deepLinkMatch.groupValues[1]
            return NormalizedUrl(
                originalInput = rawUrl,
                normalizedUrl = "instagram://media?id=$mediaId",
                host = "instagram.com",
                platform = Platform.INSTAGRAM,
                needsRedirectResolution = false,
            )
        }

        val withScheme = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.contains("://") -> return null
            else -> "https://$trimmed"
        }

        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        val host = parsed.host.lowercase().removeSuffix(".")
        val platform = Platform.fromHost(host)

        val rebuilt = parsed.newBuilder()
            .scheme(if (platform != null) "https" else parsed.scheme)
            .host(if (platform == Platform.THREADS && host.endsWith("threads.net")) {
                "www.threads.com"
            } else {
                host
            })
            .fragment(null)
            .build()

        val effectiveHost = rebuilt.host.lowercase()
        val needsRedirect = needsRedirectResolution(platform, effectiveHost, rebuilt.pathSegments)

        return NormalizedUrl(
            originalInput = rawUrl,
            normalizedUrl = rebuilt.toString(),
            host = effectiveHost,
            platform = platform,
            needsRedirectResolution = needsRedirect,
        )
    }

    fun matchCanonicalUrl(url: String): UrlMatch? {
        val normalized = normalize(url) ?: return null
        val platform = normalized.platform ?: return null

        if (normalized.normalizedUrl.startsWith("instagram://media?id=", ignoreCase = true)) {
            val id = normalized.normalizedUrl.substringAfter("id=")
            return UrlMatch(
                platform = Platform.INSTAGRAM,
                canonicalUrl = normalized.normalizedUrl,
                contentId = id,
                mediaHint = UrlMediaHint.POST,
            )
        }

        val httpUrl = normalized.normalizedUrl.toHttpUrlOrNull() ?: return null
        val segments = httpUrl.pathSegments.filter { it.isNotEmpty() }

        return when (platform) {
            Platform.YOUTUBE -> matchYouTube(httpUrl, segments)
            Platform.TIKTOK -> matchTikTok(httpUrl, segments)
            Platform.INSTAGRAM -> matchInstagram(httpUrl, segments)
            Platform.X -> matchX(httpUrl, segments)
            Platform.THREADS -> matchThreads(httpUrl, segments)
        }
    }

    private fun needsRedirectResolution(
        platform: Platform?,
        host: String,
        segments: List<String>,
    ): Boolean {
        val nonEmpty = segments.filter { it.isNotEmpty() }
        val first = nonEmpty.firstOrNull()?.lowercase() ?: return false
        return when (platform) {
            Platform.INSTAGRAM -> first == "share"
            Platform.X -> host == "t.co"
            Platform.TIKTOK -> host == "vm.tiktok.com" || host == "vt.tiktok.com" || first == "t"
            Platform.THREADS -> first == "share" || first == "t"
            else -> false
        }
    }

    private fun matchYouTube(httpUrl: HttpUrl, segments: List<String>): UrlMatch? {
        val host = httpUrl.host.lowercase()
        val first = segments.firstOrNull()?.lowercase()

        if (host == "youtu.be") {
            val id = segments.firstOrNull()?.takeIf { ytIdPattern.matches(it) } ?: return null
            return UrlMatch(
                platform = Platform.YOUTUBE,
                canonicalUrl = "https://www.youtube.com/watch?v=$id",
                contentId = id,
                mediaHint = UrlMediaHint.VIDEO,
            )
        }

        return when (first) {
            "watch" -> {
                val id = httpUrl.queryParameter("v")?.takeIf { ytIdPattern.matches(it) } ?: return null
                UrlMatch(
                    platform = Platform.YOUTUBE,
                    canonicalUrl = "https://www.youtube.com/watch?v=$id",
                    contentId = id,
                    mediaHint = UrlMediaHint.VIDEO,
                )
            }

            "shorts" -> {
                val id = segments.getOrNull(1)?.takeIf { ytIdPattern.matches(it) } ?: return null
                UrlMatch(
                    platform = Platform.YOUTUBE,
                    canonicalUrl = "https://www.youtube.com/shorts/$id",
                    contentId = id,
                    mediaHint = UrlMediaHint.SHORT,
                )
            }

            "live" -> {
                val id = segments.getOrNull(1)?.takeIf { ytIdPattern.matches(it) } ?: return null
                UrlMatch(
                    platform = Platform.YOUTUBE,
                    canonicalUrl = "https://www.youtube.com/live/$id",
                    contentId = id,
                    mediaHint = UrlMediaHint.LIVE,
                )
            }

            "embed", "v" -> {
                val id = segments.getOrNull(1)?.takeIf { ytIdPattern.matches(it) } ?: return null
                UrlMatch(
                    platform = Platform.YOUTUBE,
                    canonicalUrl = "https://www.youtube.com/watch?v=$id",
                    contentId = id,
                    mediaHint = UrlMediaHint.VIDEO,
                )
            }

            "playlist" -> UrlMatch(
                platform = Platform.YOUTUBE,
                canonicalUrl = httpUrl.newBuilder().fragment(null).build().toString(),
                contentId = httpUrl.queryParameter("list"),
                mediaHint = UrlMediaHint.UNSUPPORTED_SUBPATH,
            )

            else -> null
        }
    }

    private fun matchTikTok(httpUrl: HttpUrl, segments: List<String>): UrlMatch? {
        val host = httpUrl.host.lowercase()
        val first = segments.firstOrNull()?.lowercase() ?: return null

        if (host == "vm.tiktok.com" || host == "vt.tiktok.com" || first == "t") {
            return UrlMatch(
                platform = Platform.TIKTOK,
                canonicalUrl = httpUrl.newBuilder().fragment(null).build().toString(),
                contentId = if (first == "t") segments.getOrNull(1) else first,
                mediaHint = UrlMediaHint.UNKNOWN,
            )
        }

        if (first == "v" && host == "m.tiktok.com") {
            val rawId = segments.getOrNull(1)?.removeSuffix(".html") ?: return null
            if (!digitsPattern.matches(rawId)) return null
            return UrlMatch(
                platform = Platform.TIKTOK,
                canonicalUrl = "https://www.tiktok.com/video/$rawId",
                contentId = rawId,
                mediaHint = UrlMediaHint.VIDEO,
            )
        }

        if (first == "live") {
            return UrlMatch(
                platform = Platform.TIKTOK,
                canonicalUrl = httpUrl.toString(),
                mediaHint = UrlMediaHint.UNSUPPORTED_SUBPATH,
            )
        }

        if (first.startsWith("@")) {
            val kind = segments.getOrNull(1)?.lowercase()
            return when (kind) {
                "video" -> {
                    val id = segments.getOrNull(2)?.takeIf { digitsPattern.matches(it) } ?: return null
                    UrlMatch(
                        platform = Platform.TIKTOK,
                        canonicalUrl = "https://www.tiktok.com/${segments[0]}/video/$id",
                        contentId = id,
                        mediaHint = UrlMediaHint.VIDEO,
                    )
                }

                "photo" -> {
                    val id = segments.getOrNull(2)?.takeIf { digitsPattern.matches(it) } ?: return null
                    UrlMatch(
                        platform = Platform.TIKTOK,
                        canonicalUrl = "https://www.tiktok.com/${segments[0]}/photo/$id",
                        contentId = id,
                        mediaHint = UrlMediaHint.PHOTO_OR_SLIDESHOW,
                    )
                }

                "live" -> UrlMatch(
                    platform = Platform.TIKTOK,
                    canonicalUrl = "https://www.tiktok.com/${segments[0]}/live",
                    mediaHint = UrlMediaHint.UNSUPPORTED_SUBPATH,
                )

                else -> null
            }
        }

        if (first == "video" || first == "photo") {
            val id = segments.getOrNull(1)?.takeIf { digitsPattern.matches(it) } ?: return null
            return UrlMatch(
                platform = Platform.TIKTOK,
                canonicalUrl = "https://www.tiktok.com/$first/$id",
                contentId = id,
                mediaHint = if (first == "photo") UrlMediaHint.PHOTO_OR_SLIDESHOW else UrlMediaHint.VIDEO,
            )
        }

        return null
    }

    private fun matchInstagram(httpUrl: HttpUrl, segments: List<String>): UrlMatch? {
        val first = segments.firstOrNull()?.lowercase() ?: return null

        if (first == "share") {
            val code = when {
                segments.size >= 3 && segments[1].lowercase() in setOf("p", "reel", "r") -> segments[2]
                segments.size >= 2 -> segments[1]
                else -> return null
            }
            return UrlMatch(
                platform = Platform.INSTAGRAM,
                canonicalUrl = httpUrl.newBuilder().fragment(null).build().toString(),
                contentId = code,
                mediaHint = UrlMediaHint.UNKNOWN,
            )
        }

        if (first == "stories") {
            val userOrHighlights = segments.getOrNull(1) ?: return null
            val storyId = segments.getOrNull(2)
            val canonical = if (storyId != null) {
                "https://www.instagram.com/stories/$userOrHighlights/$storyId/"
            } else {
                "https://www.instagram.com/stories/$userOrHighlights/"
            }
            return UrlMatch(
                platform = Platform.INSTAGRAM,
                canonicalUrl = canonical,
                contentId = storyId ?: userOrHighlights,
                mediaHint = UrlMediaHint.STORY,
            )
        }

        if (first == "reels" && segments.getOrNull(1)?.lowercase() == "audio") {
            return UrlMatch(
                platform = Platform.INSTAGRAM,
                canonicalUrl = httpUrl.toString(),
                contentId = segments.getOrNull(2),
                mediaHint = UrlMediaHint.UNSUPPORTED_SUBPATH,
            )
        }

        val (kind, code) = when {
            first in setOf("p", "reel", "reels", "tv") && segments.size >= 2 -> {
                first to segments[1]
            }
            segments.size >= 3 && segments[1].lowercase() in setOf("p", "reel", "reels", "tv") -> {
                segments[1].lowercase() to segments[2]
            }
            else -> return null
        }

        if (code.isBlank()) return null

        return when (kind) {
            "p" -> UrlMatch(
                platform = Platform.INSTAGRAM,
                canonicalUrl = "https://www.instagram.com/p/$code/",
                contentId = code,
                mediaHint = UrlMediaHint.POST,
            )

            "reel", "reels" -> UrlMatch(
                platform = Platform.INSTAGRAM,
                canonicalUrl = "https://www.instagram.com/reel/$code/",
                contentId = code,
                mediaHint = UrlMediaHint.REEL,
            )

            "tv" -> UrlMatch(
                platform = Platform.INSTAGRAM,
                canonicalUrl = "https://www.instagram.com/tv/$code/",
                contentId = code,
                mediaHint = UrlMediaHint.VIDEO,
            )

            else -> null
        }
    }

    private fun matchX(httpUrl: HttpUrl, segments: List<String>): UrlMatch? {
        val host = httpUrl.host.lowercase()
        val first = segments.firstOrNull()?.lowercase() ?: return null

        if (host == "t.co") {
            return UrlMatch(
                platform = Platform.X,
                canonicalUrl = httpUrl.newBuilder().fragment(null).build().toString(),
                contentId = segments.firstOrNull(),
                mediaHint = UrlMediaHint.UNKNOWN,
            )
        }

        if (first == "i") {
            val second = segments.getOrNull(1)?.lowercase() ?: return null
            return when (second) {
                "spaces", "broadcasts" -> UrlMatch(
                    platform = Platform.X,
                    canonicalUrl = httpUrl.toString(),
                    contentId = segments.getOrNull(2),
                    mediaHint = UrlMediaHint.UNSUPPORTED_SUBPATH,
                )

                "web" -> {
                    val statusSeg = segments.getOrNull(2)?.lowercase()
                    val id = segments.getOrNull(3)?.takeIf { digitsPattern.matches(it) } ?: return null
                    if (statusSeg != "status" && statusSeg != "statuses") return null
                    UrlMatch(
                        platform = Platform.X,
                        canonicalUrl = "https://x.com/i/web/status/$id",
                        contentId = id,
                        mediaHint = statusMediaHint(segments.getOrNull(4)),
                    )
                }

                "status", "statuses" -> {
                    val id = segments.getOrNull(2)?.takeIf { digitsPattern.matches(it) } ?: return null
                    UrlMatch(
                        platform = Platform.X,
                        canonicalUrl = "https://x.com/i/web/status/$id",
                        contentId = id,
                        mediaHint = statusMediaHint(segments.getOrNull(3)),
                    )
                }

                "videos" -> {
                    val idCandidate = if (segments.getOrNull(2)?.equals("tweet", ignoreCase = true) == true) {
                        segments.getOrNull(3)
                    } else {
                        segments.getOrNull(2)
                    }
                    val id = idCandidate?.takeIf { digitsPattern.matches(it) } ?: return null
                    UrlMatch(
                        platform = Platform.X,
                        canonicalUrl = "https://x.com/i/web/status/$id",
                        contentId = id,
                        mediaHint = UrlMediaHint.VIDEO,
                    )
                }

                "cards" -> {
                    if (segments.getOrNull(2)?.lowercase() == "tfw" && segments.getOrNull(3)?.lowercase() == "v1") {
                        val id = segments.getOrNull(4)?.takeIf { digitsPattern.matches(it) } ?: return null
                        UrlMatch(
                            platform = Platform.X,
                            canonicalUrl = "https://x.com/i/web/status/$id",
                            contentId = id,
                            mediaHint = UrlMediaHint.VIDEO,
                        )
                    } else {
                        null
                    }
                }

                else -> null
            }
        }

        val second = segments.getOrNull(1)?.lowercase()
        if (second == "status" || second == "statuses") {
            val id = segments.getOrNull(2)?.takeIf { digitsPattern.matches(it) } ?: return null
            val handle = segments[0]
            return UrlMatch(
                platform = Platform.X,
                canonicalUrl = "https://x.com/$handle/status/$id",
                contentId = id,
                mediaHint = statusMediaHint(segments.getOrNull(3)),
            )
        }

        return null
    }

    private fun statusMediaHint(suffix: String?): UrlMediaHint = when (suffix?.lowercase()) {
        "video" -> UrlMediaHint.VIDEO
        "photo" -> UrlMediaHint.PHOTO_OR_SLIDESHOW
        else -> UrlMediaHint.STATUS
    }

    private fun matchThreads(httpUrl: HttpUrl, segments: List<String>): UrlMatch? {
        val first = segments.firstOrNull() ?: return null

        if (first.startsWith("@") && segments.getOrNull(1)?.equals("post", ignoreCase = true) == true) {
            val code = segments.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return null
            return UrlMatch(
                platform = Platform.THREADS,
                canonicalUrl = "https://www.threads.com/$first/post/$code",
                contentId = code,
                mediaHint = UrlMediaHint.POST,
            )
        }

        if (first.equals("t", ignoreCase = true)) {
            val code = segments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
            return UrlMatch(
                platform = Platform.THREADS,
                canonicalUrl = "https://www.threads.com/t/$code",
                contentId = code,
                mediaHint = UrlMediaHint.POST,
            )
        }

        if (first.equals("share", ignoreCase = true)) {
            val code = segments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
            return UrlMatch(
                platform = Platform.THREADS,
                canonicalUrl = "https://www.threads.com/share/$code",
                contentId = code,
                mediaHint = UrlMediaHint.UNKNOWN,
            )
        }

        return null
    }

    private fun cleanExtractedToken(token: String): String {
        var result = token.trim()
        while (result.isNotEmpty() && result.last() in trailingPunctuation) {
            result = result.dropLast(1)
        }
        return result
    }
}
