package com.meloder.app.data

import com.meloder.app.data.storage.MediaStorePathHelper
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MediaStorePathHelperTest {

    @Test
    fun `relativePathFor routes all 5 platforms to expected subfolders`() {
        val expected = mapOf(
            Platform.YOUTUBE to "YouTube",
            Platform.TIKTOK to "TikTok",
            Platform.INSTAGRAM to "Instagram",
            Platform.X to "X",
            Platform.THREADS to "Threads",
        )

        expected.forEach { (platform, folder) ->
            assertEquals(
                "Movies/Meloder/$folder",
                MediaStorePathHelper.relativePathFor(platform, MediaType.VIDEO, DownloadPreset.VIDEO_1080P),
            )
            assertEquals(
                "Music/Meloder/$folder",
                MediaStorePathHelper.relativePathFor(platform, MediaType.AUDIO, DownloadPreset.AUDIO_M4A),
            )
            assertEquals(
                "Music/Meloder/$folder",
                MediaStorePathHelper.relativePathFor(platform, MediaType.VIDEO, DownloadPreset.AUDIO_MP3),
            )
            assertEquals(
                "Pictures/Meloder/$folder",
                MediaStorePathHelper.relativePathFor(platform, MediaType.IMAGE, DownloadPreset.IMAGE_ORIGINAL),
            )
            assertEquals(
                "Pictures/Meloder/$folder",
                MediaStorePathHelper.relativePathFor(platform, MediaType.GIF, DownloadPreset.GIF_CONVERT),
            )
            assertEquals(
                "Movies/Meloder/$folder",
                MediaStorePathHelper.relativePathFor(platform, MediaType.GIF, DownloadPreset.GIF_MP4),
            )
        }
    }

    @Test
    fun `sanitizeFileName removes illegal chars and handles blanks`() {
        val result = MediaStorePathHelper.sanitizeFileName("  My/Cool:Video*Title? <test>  ", "mp4")
        assertEquals("My Cool Video Title test.mp4", result)
        assertFalse(result.contains('/'))
        assertFalse(result.contains(':'))

        assertEquals(
            "meloder_media.jpg",
            MediaStorePathHelper.sanitizeFileName("///...", ".JPG"),
        )
    }

    @Test
    fun `sanitizeFileName truncates overly long titles`() {
        val longTitle = "a".repeat(200)
        val fileName = MediaStorePathHelper.sanitizeFileName(longTitle, "mp3", maxBaseLength = 40)
        assertEquals(44, fileName.length) // 40 + ".mp3"
    }

    @Test
    fun `resolveExtension and mimeTypeFor handle common media formats`() {
        assertEquals(
            "jpg",
            MediaStorePathHelper.resolveExtension("photo.jpeg", DownloadPreset.IMAGE_ORIGINAL),
        )
        assertEquals(
            "webp",
            MediaStorePathHelper.resolveExtension("download.tmp", DownloadPreset.IMAGE_ORIGINAL, "image/webp"),
        )
        assertEquals(
            "audio/mpeg",
            MediaStorePathHelper.mimeTypeFor("mp3", MediaType.AUDIO, DownloadPreset.AUDIO_MP3),
        )
        assertEquals(
            "image/gif",
            MediaStorePathHelper.mimeTypeFor("gif", MediaType.GIF, DownloadPreset.GIF_CONVERT),
        )
        assertEquals(
            "video/mp4",
            MediaStorePathHelper.mimeTypeFor("mp4", MediaType.VIDEO, DownloadPreset.VIDEO_BEST),
        )
    }
}
