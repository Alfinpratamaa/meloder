package com.meloder.app.engine

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpOptionsBuilderTest {

    @Test
    fun `video presets prefer H264 AAC MP4 and set merge output format`() {
        val heights = mapOf(
            DownloadPreset.VIDEO_BEST to null,
            DownloadPreset.VIDEO_1080P to "1080",
            DownloadPreset.VIDEO_720P to "720",
            DownloadPreset.VIDEO_480P to "480",
        )

        heights.forEach { (preset, height) ->
            val args = YtDlpOptionsBuilder.buildFormatArgs(preset, Platform.YOUTUBE)
            val format = args.first { it.first == "-f" }.second.orEmpty()
            assertTrue("Expected avc1 preference for $preset", format.contains("vcodec^=avc1"))
            assertTrue("Expected mp4a preference for $preset", format.contains("acodec^=mp4a"))
            if (height != null) {
                assertTrue("Expected height<=$height for $preset", format.contains("height<=$height"))
            }
            assertTrue(args.contains("--merge-output-format" to "mp4"))
            assertTrue(args.contains("--remux-video" to "mp4"))
        }
    }

    @Test
    fun `non-youtube video presets do not force remux`() {
        val args = YtDlpOptionsBuilder.buildFormatArgs(DownloadPreset.VIDEO_720P, Platform.TIKTOK)
        assertTrue(args.contains("--merge-output-format" to "mp4"))
        assertFalse(args.any { it.first == "--remux-video" })
    }

    @Test
    fun `audio presets extract m4a and mp3`() {
        val m4a = YtDlpOptionsBuilder.buildFormatArgs(DownloadPreset.AUDIO_M4A, Platform.YOUTUBE)
        assertTrue(m4a.any { it.first == "-x" })
        assertTrue(m4a.contains("--audio-format" to "m4a"))
        assertTrue(m4a.contains("--audio-quality" to "0"))

        val mp3 = YtDlpOptionsBuilder.buildFormatArgs(DownloadPreset.AUDIO_MP3, Platform.TIKTOK)
        assertTrue(mp3.any { it.first == "-x" })
        assertTrue(mp3.contains("--audio-format" to "mp3"))
        assertTrue(mp3.contains("--audio-quality" to "0"))
    }

    @Test
    fun `gif presets request mp4 source`() {
        val mp4 = YtDlpOptionsBuilder.buildFormatArgs(DownloadPreset.GIF_MP4, Platform.X)
        val convert = YtDlpOptionsBuilder.buildFormatArgs(DownloadPreset.GIF_CONVERT, Platform.X)
        assertTrue(mp4.contains("--merge-output-format" to "mp4"))
        assertTrue(convert.contains("--merge-output-format" to "mp4"))
    }

    @Test
    fun `common args never duplicate js-runtimes or ffmpeg-location`() {
        Platform.entries.forEach { platform ->
            val metaArgs = YtDlpOptionsBuilder.buildCommonArgs(
                platform = platform,
                cookieFilePath = "/data/user/0/com.meloder.app/files/cookies/shared.txt",
                playlistIndex = null,
                engineVersion = "2026.01.01",
                forMetadataOnly = true,
            )
            val dlArgs = YtDlpOptionsBuilder.buildCommonArgs(
                platform = platform,
                cookieFilePath = null,
                playlistIndex = 2,
                engineVersion = "2026.01.01",
                forMetadataOnly = false,
            )
            assertFalse(metaArgs.any { it.first == "--js-runtimes" || it.first == "--ffmpeg-location" })
            assertFalse(dlArgs.any { it.first == "--js-runtimes" || it.first == "--ffmpeg-location" })
            assertTrue(metaArgs.contains("--cookies" to "/data/user/0/com.meloder.app/files/cookies/shared.txt"))
            assertTrue(dlArgs.contains("--playlist-items" to "2"))
        }
    }

    @Test
    fun `no-playlist is set on download when playlistIndex is null`() {
        val args = YtDlpOptionsBuilder.buildCommonArgs(
            platform = Platform.INSTAGRAM,
            cookieFilePath = null,
            playlistIndex = null,
            engineVersion = null,
            forMetadataOnly = false,
        )
        assertTrue(args.any { it.first == "--no-playlist" })
        assertFalse(args.any { it.first == "--playlist-items" })
        assertFalse(args.any { it.first == "--remote-components" })
    }

    @Test
    fun `supportsEjsRemoteComponents checks exact yt-dlp date threshold`() {
        assertFalse(YtDlpOptionsBuilder.supportsEjsRemoteComponents(null))
        assertFalse(YtDlpOptionsBuilder.supportsEjsRemoteComponents("invalid"))
        assertFalse(YtDlpOptionsBuilder.supportsEjsRemoteComponents("2025.10.22"))
        assertFalse(YtDlpOptionsBuilder.supportsEjsRemoteComponents("2025.11.11"))
        assertTrue(YtDlpOptionsBuilder.supportsEjsRemoteComponents("2025.11.12"))
        assertTrue(YtDlpOptionsBuilder.supportsEjsRemoteComponents("2026.03.15"))

        val ytArgs = YtDlpOptionsBuilder.buildCommonArgs(
            platform = Platform.YOUTUBE,
            cookieFilePath = null,
            playlistIndex = null,
            engineVersion = "2025.12.01",
            forMetadataOnly = true,
        )
        assertEquals(
            "ejs:github",
            ytArgs.first { it.first == "--remote-components" }.second,
        )
    }
}
