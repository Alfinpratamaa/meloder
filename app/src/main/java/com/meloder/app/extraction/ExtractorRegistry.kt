package com.meloder.app.extraction

import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.Platform
import java.io.File

class ExtractorRegistry(
    private val extractors: List<PlatformExtractor>,
    private val redirectResolver: RedirectResolver,
) {

    fun extractUrls(rawText: String): List<String> = UrlNormalizer.extractUrls(rawText)

    fun detectPlatform(rawUrl: String): Platform? = UrlNormalizer.normalize(rawUrl)?.platform

    suspend fun resolve(
        rawUrl: String,
        cookieFileProvider: suspend (Platform) -> File? = { null },
    ): ExtractionResult {
        val initialNormalized = UrlNormalizer.normalize(rawUrl)
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported("Please enter a valid link."),
            )

        val initialPlatform = initialNormalized.platform
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported(
                    "Meloder supports YouTube, TikTok, Instagram, X, and Threads links.",
                    details = initialNormalized.host,
                ),
            )

        var workingNormalized = initialNormalized
        if (!workingNormalized.needsRedirectResolution) {
            val earlyMatch = UrlNormalizer.matchCanonicalUrl(workingNormalized.normalizedUrl)
            if (earlyMatch?.isUnsupported == true) {
                return ExtractionResult.Failure(unsupportedSubpathError(earlyMatch))
            }
        } else {
            val resolvedResult = redirectResolver.resolve(workingNormalized.normalizedUrl)
            if (resolvedResult.isFailure) {
                val err = resolvedResult.exceptionOrNull()
                if (initialPlatform == Platform.THREADS) {
                    // Threads /t/ and /share/ can still be fetched directly by ThreadsExtractor SSR fallback.
                } else {
                    return ExtractionResult.Failure(
                        ExtractionErrorMapper.fromNetworkException(
                            initialPlatform,
                            err ?: IllegalStateException("Redirect failed"),
                        ),
                    )
                }
            } else {
                val expanded = resolvedResult.getOrThrow()
                val reNormalized = UrlNormalizer.normalize(expanded)
                if (reNormalized == null) {
                    return ExtractionResult.Failure(
                        ExtractionErrorMapper.unsupported(
                            "The shortened link redirected to an invalid URL.",
                            details = expanded,
                        ),
                    )
                }
                if (reNormalized.platform == null) {
                    return if (initialPlatform == Platform.INSTAGRAM && expanded.contains("/accounts/login", ignoreCase = true)) {
                        ExtractionResult.Failure(
                            ExtractionErrorMapper.fromHttpStatus(Platform.INSTAGRAM, 401, expanded),
                        )
                    } else {
                        ExtractionResult.Failure(
                            ExtractionErrorMapper.unsupported(
                                "This shortened link doesn't point to a supported platform post.",
                                details = reNormalized.host,
                            ),
                        )
                    }
                }
                workingNormalized = reNormalized
            }
        }

        if (workingNormalized.platform == Platform.INSTAGRAM &&
            workingNormalized.normalizedUrl.contains("/accounts/login", ignoreCase = true)
        ) {
            return ExtractionResult.Failure(
                ExtractionErrorMapper.fromHttpStatus(Platform.INSTAGRAM, 401, workingNormalized.normalizedUrl),
            )
        }

        val canonicalMatch = UrlNormalizer.matchCanonicalUrl(workingNormalized.normalizedUrl)
        if (canonicalMatch?.isUnsupported == true) {
            return ExtractionResult.Failure(unsupportedSubpathError(canonicalMatch))
        }

        val targetUrl = canonicalMatch?.canonicalUrl ?: workingNormalized.normalizedUrl
        val extractor = extractors.firstOrNull { it.canHandle(targetUrl) }
            ?: return ExtractionResult.Failure(
                ExtractionErrorMapper.unsupported(
                    "This ${workingNormalized.platform?.displayName ?: "platform"} link format isn't supported yet.",
                    details = targetUrl,
                ),
            )

        val cookieFile = if (extractor.platform.supportsCookies) {
            cookieFileProvider(extractor.platform)
        } else {
            null
        }

        return when (val result = extractor.resolveMedia(targetUrl, cookieFile)) {
            is ExtractionResult.Success -> ExtractionResult.Success(
                result.preview.copy(sourceUrl = rawUrl.trim()),
            )
            is ExtractionResult.Failure -> {
                if (result.error.code == ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA &&
                    result.error.message.isBlank()
                ) {
                    ExtractionResult.Failure(
                        ExtractionErrorMapper.unsupported("No downloadable media found at this link."),
                    )
                } else {
                    result
                }
            }
        }
    }

    private fun unsupportedSubpathError(match: UrlMatch) = when (match.platform) {
        Platform.YOUTUBE -> ExtractionErrorMapper.unsupported(
            "YouTube playlists aren't supported directly. Paste individual video or Short links instead.",
            details = match.canonicalUrl,
        )
        Platform.TIKTOK -> ExtractionErrorMapper.unsupported(
            "TikTok live streams aren't supported yet.",
            details = match.canonicalUrl,
        )
        Platform.INSTAGRAM -> ExtractionErrorMapper.unsupported(
            "Instagram audio pages aren't supported. Share the Reel or post link instead.",
            details = match.canonicalUrl,
        )
        Platform.X -> ExtractionErrorMapper.unsupported(
            "X Spaces and live broadcasts aren't supported yet.",
            details = match.canonicalUrl,
        )
        Platform.THREADS -> ExtractionErrorMapper.unsupported(
            "This Threads link format isn't supported.",
            details = match.canonicalUrl,
        )
    }
}
