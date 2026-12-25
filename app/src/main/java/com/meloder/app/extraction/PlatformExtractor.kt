package com.meloder.app.extraction

import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.Platform
import java.io.File

data class NormalizedUrl(
    val originalInput: String,
    val normalizedUrl: String,
    val host: String,
    val platform: Platform?,
    val needsRedirectResolution: Boolean = false,
)

enum class UrlMediaHint {
    UNKNOWN,
    VIDEO,
    SHORT,
    PHOTO_OR_SLIDESHOW,
    REEL,
    STORY,
    POST,
    STATUS,
    LIVE,
    UNSUPPORTED_SUBPATH,
}

data class UrlMatch(
    val platform: Platform,
    val canonicalUrl: String,
    val contentId: String? = null,
    val mediaHint: UrlMediaHint = UrlMediaHint.UNKNOWN,
) {
    val isUnsupported: Boolean get() = mediaHint == UrlMediaHint.UNSUPPORTED_SUBPATH
}

interface PlatformExtractor {
    val platform: Platform

    fun canHandle(url: String): Boolean

    suspend fun resolveMedia(
        url: String,
        cookieFile: File? = null,
    ): ExtractionResult
}
