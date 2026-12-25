package com.meloder.app.extraction.youtube

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import com.meloder.app.engine.YtDlpFormatMetadata
import com.meloder.app.engine.YtDlpRunner
import com.meloder.app.engine.YtDlpVideoMetadata
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeExtractorTest {

    @Test
    fun `video metadata populates presets accurately up to detected height`() = runTest {
        val runner = mockk<YtDlpRunner>()
        coEvery { runner.fetchMetadata("https://www.youtube.com/watch?v=dQw4w9WgXcQ", Platform.YOUTUBE, null, any()) } returns
            Result.success(
                YtDlpVideoMetadata(
                    id = "dQw4w9WgXcQ",
                    title = "Sample 720p Video",
                    channel = "TestChannel",
                    thumbnail = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                    durationSeconds = 212L,
                    formats = listOf(
                        YtDlpFormatMetadata(formatId = "22", ext = "mp4", width = 1280, height = 720, vcodec = "avc1", acodec = "mp4a"),
                        YtDlpFormatMetadata(formatId = "140", ext = "m4a", vcodec = "none", acodec = "mp4a"),
                    ),
                ),
            )

        val extractor = YouTubeExtractor(runner)
        val result = extractor.resolveMedia("https://youtu.be/dQw4w9WgXcQ?si=share")

        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.VIDEO, preview.mediaType)
        assertEquals("TestChannel", preview.author)
        val presets = preview.items.single().supportedPresets
        assertTrue(DownloadPreset.VIDEO_BEST in presets)
        assertFalse(DownloadPreset.VIDEO_1080P in presets)
        assertTrue(DownloadPreset.VIDEO_720P in presets)
        assertTrue(DownloadPreset.VIDEO_480P in presets)
        assertTrue(DownloadPreset.AUDIO_M4A in presets)
        assertTrue(DownloadPreset.AUDIO_MP3 in presets)
    }

    @Test
    fun `shorts url resolves cleanly`() = runTest {
        val runner = mockk<YtDlpRunner>()
        coEvery { runner.fetchMetadata("https://www.youtube.com/shorts/abcDEF12345", Platform.YOUTUBE, null, any()) } returns
            Result.success(
                YtDlpVideoMetadata(
                    id = "abcDEF12345",
                    title = "Short clip",
                    uploader = "Creator",
                    durationSeconds = 30L,
                    formats = listOf(
                        YtDlpFormatMetadata(width = 1080, height = 1920, vcodec = "avc1", acodec = "mp4a"),
                    ),
                ),
            )

        val extractor = YouTubeExtractor(runner)
        val result = extractor.resolveMedia("https://www.youtube.com/shorts/abcDEF12345")

        assertTrue(result is ExtractionResult.Success)
        assertTrue(DownloadPreset.VIDEO_1080P in (result as ExtractionResult.Success).preview.items.single().supportedPresets)
    }

    @Test
    fun `audio only formats produce AUDIO media type`() = runTest {
        val runner = mockk<YtDlpRunner>()
        coEvery { runner.fetchMetadata(any(), Platform.YOUTUBE, null, any()) } returns Result.success(
            YtDlpVideoMetadata(
                id = "abcDEF12345",
                title = "Track",
                formats = listOf(YtDlpFormatMetadata(ext = "m4a", vcodec = "none", acodec = "mp4a")),
            ),
        )

        val result = YouTubeExtractor(runner).resolveMedia("https://www.youtube.com/watch?v=abcDEF12345")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.AUDIO, preview.mediaType)
        assertEquals(listOf(DownloadPreset.AUDIO_M4A, DownloadPreset.AUDIO_MP3), preview.items.single().supportedPresets)
    }

    @Test
    fun `maps drm private bot check age gate and live errors`() = runTest {
        val runner = mockk<YtDlpRunner>()
        val extractor = YouTubeExtractor(runner)
        val url = "https://www.youtube.com/watch?v=abcDEF12345"

        val cases = listOf(
            "ERROR: [youtube] This video is DRM protected" to ExtractionErrorCode.DRM_PROTECTED,
            "ERROR: [youtube] Private video. Sign in if you've been granted access" to ExtractionErrorCode.PRIVATE,
            "ERROR: [youtube] Sign in to confirm you're not a bot." to ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK,
            "ERROR: [youtube] Sign in to confirm your age" to ExtractionErrorCode.AGE_OR_NSFW_GATED,
            "ERROR: [youtube] This live event will begin in 3 hours" to ExtractionErrorCode.LIVE_OR_UPCOMING,
            "ERROR: [youtube] Join this channel to get access to members-only content" to ExtractionErrorCode.MEMBERS_OR_SUBSCRIPTION_ONLY,
        )

        cases.forEach { (message, expectedCode) ->
            coEvery { runner.fetchMetadata(any(), Platform.YOUTUBE, null, any()) } returns
                Result.failure(IllegalStateException(message))
            val result = extractor.resolveMedia(url)
            assertTrue("Expected failure for: $message", result is ExtractionResult.Failure)
            assertEquals("Mismatch for: $message", expectedCode, (result as ExtractionResult.Failure).error.code)
        }
    }
}
