package com.meloder.app.extraction

import com.meloder.app.domain.model.ExtractionError
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.Platform
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

object ExtractionErrorMapper {

    fun fromYtDlpError(
        platform: Platform,
        throwable: Throwable? = null,
        rawMessage: String? = null,
    ): ExtractionError {
        val combined = buildString {
            if (!rawMessage.isNullOrBlank()) append(rawMessage)
            val throwableMessage = throwable?.message
            if (!throwableMessage.isNullOrBlank() && throwableMessage != rawMessage) {
                if (isNotEmpty()) append('\n')
                append(throwableMessage)
            }
        }
        val lower = combined.lowercase()
        val details = combined.take(MAX_DETAIL_LENGTH).ifBlank { throwable?.javaClass?.simpleName }
        val allowCookies = platform.supportsCookies

        return when {
            lower.containsAny(
                "drm protected",
                "this video is drm",
                "widevine",
                "encrypted media",
            ) -> ExtractionError(
                code = ExtractionErrorCode.DRM_PROTECTED,
                message = "This media is DRM-protected and can't be downloaded.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "live event will begin",
                "premieres in",
                "this live event",
                "live stream is offline",
                "is live",
            ) -> ExtractionError(
                code = ExtractionErrorCode.LIVE_OR_UPCOMING,
                message = "Live streams and upcoming premieres aren't supported yet.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "members-only",
                "members only",
                "join this channel",
                "subscription required",
                "subscriber-only",
            ) -> ExtractionError(
                code = ExtractionErrorCode.MEMBERS_OR_SUBSCRIPTION_ONLY,
                message = "This content is restricted to paying members or subscribers.",
                technicalDetails = details,
                suggestCookies = allowCookies,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "private video",
                "this account is private",
                "protected tweets",
                "this post is private",
                "user is private",
                "video is private",
            ) -> ExtractionError(
                code = ExtractionErrorCode.PRIVATE,
                message = "This post is private. Meloder only downloads publicly accessible content.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "sign in to confirm you're not a bot",
                "sign in to confirm you\u2019re not a bot",
                "not a bot",
                "http error 429",
                "too many requests",
                "rate limit",
                "rate-limit",
                "checkpoint",
                "challenge_required",
                "please wait a few minutes",
            ) -> ExtractionError(
                code = ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK,
                message = buildRateLimitMessage(platform),
                technicalDetails = details,
                suggestCookies = allowCookies,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "sign in to confirm your age",
                "age-restricted",
                "age restricted",
                "age-gated",
                "inappropriate for some users",
                "nsfw",
                "sensitive content",
            ) -> ExtractionError(
                code = ExtractionErrorCode.AGE_OR_NSFW_GATED,
                message = if (allowCookies) {
                    "This post is age-restricted or marked sensitive. Import ${platform.cookieDomain} cookies in Settings to try again."
                } else {
                    "This post is age-restricted or marked sensitive and can't be accessed publicly."
                },
                technicalDetails = details,
                suggestCookies = allowCookies,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "not available in your country",
                "geo-restricted",
                "geoblocked",
                "blocked it in your country",
                "region-locked",
            ) -> ExtractionError(
                code = ExtractionErrorCode.GEO_RESTRICTED,
                message = "This content isn't available in your region.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "login required",
                "log in to continue",
                "you need to log in",
                "sign in to view",
                "empty media response",
                "authentication required",
            ) -> ExtractionError(
                code = ExtractionErrorCode.LOGIN_REQUIRED,
                message = if (allowCookies) {
                    "${platform.displayName} requires a signed-in session for this link. Import cookies.txt in Settings to continue."
                } else {
                    "${platform.displayName} requires a login to view this link. Meloder supports public ${platform.displayName} posts only."
                },
                technicalDetails = details,
                suggestCookies = allowCookies,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "video unavailable",
                "has been removed",
                "does not exist",
                "no longer available",
                "account has been terminated",
                "this tweet is unavailable",
                "post isn't available",
                "page isn't available",
                "http error 404",
                "http error 410",
                "status code 10204",
                "deleted",
            ) -> ExtractionError(
                code = ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
                message = "This post was deleted or is no longer available.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            lower.containsAny(
                "unable to extract",
                "universal data for rehydration",
                "failed to parse json",
                "signature extraction failed",
                "no supported javascript runtime",
            ) -> ExtractionError(
                code = ExtractionErrorCode.SCHEMA_DRIFT,
                message = "${platform.displayName} changed its page format. Try updating the engine in Settings.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = true,
            )

            lower.containsAny(
                "unsupported url",
                "no video formats found",
                "no video could be found",
                "there is no video in this post",
            ) -> ExtractionError(
                code = ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA,
                message = "No downloadable media was found at this link.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            throwable is IOException || lower.containsAny(
                "timed out",
                "unable to resolve host",
                "failed to connect",
                "connection reset",
                "network is unreachable",
                "ssl",
            ) -> ExtractionError(
                code = ExtractionErrorCode.NETWORK_ERROR,
                message = "Network error while contacting ${platform.displayName}. Check your connection and retry.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            else -> ExtractionError(
                code = ExtractionErrorCode.ENGINE_ERROR,
                message = "Couldn't extract media from ${platform.displayName}. Try again or update the engine in Settings.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = true,
            )
        }
    }

    fun fromHttpStatus(
        platform: Platform,
        statusCode: Int,
        bodySnippet: String? = null,
    ): ExtractionError {
        val allowCookies = platform.supportsCookies
        val details = "HTTP $statusCode" + (bodySnippet?.take(200)?.let { ": $it" } ?: "")
        return when (statusCode) {
            401 -> ExtractionError(
                code = ExtractionErrorCode.LOGIN_REQUIRED,
                message = if (allowCookies) {
                    "${platform.displayName} requires authentication for this link. Import cookies.txt in Settings."
                } else {
                    "${platform.displayName} blocked anonymous access to this link."
                },
                technicalDetails = details,
                suggestCookies = allowCookies,
                suggestEngineUpdate = false,
            )

            403 -> ExtractionError(
                code = ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK,
                message = buildRateLimitMessage(platform),
                technicalDetails = details,
                suggestCookies = allowCookies,
                suggestEngineUpdate = false,
            )

            404, 410 -> ExtractionError(
                code = ExtractionErrorCode.DELETED_OR_UNAVAILABLE,
                message = "This post was deleted or isn't publicly available.",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = false,
            )

            429 -> ExtractionError(
                code = ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK,
                message = "${platform.displayName} temporarily rate-limited requests from this network. Wait a bit and retry.",
                technicalDetails = details,
                suggestCookies = allowCookies,
                suggestEngineUpdate = false,
            )

            else -> ExtractionError(
                code = ExtractionErrorCode.NETWORK_ERROR,
                message = "${platform.displayName} returned an unexpected response (HTTP $statusCode).",
                technicalDetails = details,
                suggestCookies = false,
                suggestEngineUpdate = statusCode >= 500,
            )
        }
    }

    fun fromNetworkException(platform: Platform, throwable: Throwable): ExtractionError {
        val message = when (throwable) {
            is SocketTimeoutException -> "Timed out while contacting ${platform.displayName}. Retry when the connection is stronger."
            is UnknownHostException -> "Couldn't reach ${platform.displayName}. Check your internet connection."
            is SSLException -> "Secure connection to ${platform.displayName} failed."
            else -> "Network error while contacting ${platform.displayName}."
        }
        return ExtractionError(
            code = ExtractionErrorCode.NETWORK_ERROR,
            message = message,
            technicalDetails = throwable.message ?: throwable.javaClass.simpleName,
            suggestCookies = false,
            suggestEngineUpdate = false,
        )
    }

    fun unsupported(message: String, details: String? = null): ExtractionError =
        ExtractionError(
            code = ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA,
            message = message,
            technicalDetails = details,
            suggestCookies = false,
            suggestEngineUpdate = false,
        )

    fun schemaDrift(platform: Platform, message: String, details: String? = null): ExtractionError =
        ExtractionError(
            code = ExtractionErrorCode.SCHEMA_DRIFT,
            message = message,
            technicalDetails = details,
            suggestCookies = false,
            suggestEngineUpdate = true,
        )

    private fun buildRateLimitMessage(platform: Platform): String = when (platform) {
        Platform.YOUTUBE -> "YouTube asked for a bot check on this network. Wait, switch networks, or optionally import burner-account cookies in Settings."
        Platform.INSTAGRAM -> "Instagram rate-limited or blocked anonymous access. Wait a few minutes or import cookies.txt in Settings."
        Platform.TIKTOK -> "TikTok temporarily blocked or rate-limited this request. Wait a moment and retry."
        Platform.X -> "X rate-limited or restricted this request. Wait a moment or import x.com cookies in Settings."
        Platform.THREADS -> "Threads blocked or rate-limited anonymous access to this post. Only public posts are supported."
    }

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { this.contains(it) }

    private const val MAX_DETAIL_LENGTH = 400
}
