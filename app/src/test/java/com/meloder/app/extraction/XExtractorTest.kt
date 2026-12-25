package com.meloder.app.extraction.x

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionEngine
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaType
import io.mockk.mockk
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XExtractorTest {

    private val extractor = XExtractor(mockk(), OkHttpClient())

    @Test
    fun `computeSyndicationToken produces non-empty base36 without dots or zeros`() {
        val token = extractor.computeSyndicationToken("1627807958632742912")
        assertTrue(token.isNotEmpty())
        assertFalse(token.contains('.'))
        assertFalse(token.contains('0'))
        assertTrue(token.all { it in '1'..'9' || it in 'a'..'z' })
    }

    @Test
    fun `doubleToBase36 handles exact integer and fractional values`() {
        assertEquals("0", extractor.doubleToBase36(0.0))
        assertEquals("a", extractor.doubleToBase36(10.0))
        assertEquals("10.i", extractor.doubleToBase36(36.5))
    }

    @Test
    fun `upgradeImageToOrig requests original resolution preserving format`() {
        assertEquals(
            "https://pbs.twimg.com/media/Abc123?format=jpg&name=orig",
            extractor.upgradeImageToOrig("https://pbs.twimg.com/media/Abc123.jpg?name=small"),
        )
        assertEquals(
            "https://pbs.twimg.com/media/Png123?format=png&name=orig",
            extractor.upgradeImageToOrig("https://pbs.twimg.com/media/Png123?format=png&name=medium"),
        )
    }

    @Test
    fun `parses multi-image tweet with name=orig`() {
        val json = """
            {
              "id_str": "1001",
              "text": "Two photos",
              "user": {"name": "Alice", "screen_name": "alice"},
              "mediaDetails": [
                {"type": "photo", "media_url_https": "https://pbs.twimg.com/media/Img1.jpg", "original_info": {"width": 1200, "height": 800}},
                {"type": "photo", "media_url_https": "https://pbs.twimg.com/media/Img2?format=png&name=large", "original_info": {"width": 1000, "height": 1000}}
              ]
            }
        """.trimIndent()

        val result = extractor.parseSyndicationJson(json, "https://x.com/alice/status/1001")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.CAROUSEL, preview.mediaType)
        assertEquals(2, preview.items.size)
        assertEquals("https://pbs.twimg.com/media/Img1?format=jpg&name=orig", preview.items[0].directMediaUrl)
        assertEquals("https://pbs.twimg.com/media/Img2?format=png&name=orig", preview.items[1].directMediaUrl)
        assertEquals(ExtractionEngine.DIRECT_HTTP, preview.items[0].extractionEngine)
    }

    @Test
    fun `parses animated_gif offering GIF and MP4 presets`() {
        val json = """
            {
              "id_str": "2002",
              "text": "Funny loop",
              "user": {"name": "Bob", "screen_name": "bob"},
              "mediaDetails": [
                {
                  "type": "animated_gif",
                  "media_url_https": "https://pbs.twimg.com/tweet_video_thumb/Loop1.jpg",
                  "video_info": {
                    "variants": [
                      {"bitrate": 0, "content_type": "video/mp4", "url": "https://video.twimg.com/tweet_video/Loop1.mp4"}
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val result = extractor.parseSyndicationJson(json, "https://x.com/bob/status/2002")
        assertTrue(result is ExtractionResult.Success)
        val item = (result as ExtractionResult.Success).preview.items.single()
        assertEquals(MediaType.GIF, item.mediaType)
        assertEquals(listOf(DownloadPreset.GIF_CONVERT, DownloadPreset.GIF_MP4), item.supportedPresets)
        assertTrue(extractor.isAnimatedGifUrl(item.directMediaUrl!!))
    }

    @Test
    fun `parses video selecting highest bitrate mp4 and distinguishes from gif`() {
        val json = """
            {
              "id_str": "3003",
              "text": "Clip",
              "user": {"name": "Carol", "screen_name": "carol"},
              "mediaDetails": [
                {
                  "type": "video",
                  "media_url_https": "https://pbs.twimg.com/ext_tw_video_thumb/3003/pu/img/thumb.jpg",
                  "video_info": {
                    "duration_millis": 14000,
                    "variants": [
                      {"content_type": "application/x-mpegURL", "url": "https://video.twimg.com/ext_tw_video/3003/pl/master.m3u8"},
                      {"bitrate": 832000, "content_type": "video/mp4", "url": "https://video.twimg.com/ext_tw_video/3003/pu/vid/640x360/low.mp4"},
                      {"bitrate": 2176000, "content_type": "video/mp4", "url": "https://video.twimg.com/ext_tw_video/3003/pu/vid/1280x720/high.mp4"}
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val result = extractor.parseSyndicationJson(json, "https://x.com/carol/status/3003")
        assertTrue(result is ExtractionResult.Success)
        val item = (result as ExtractionResult.Success).preview.items.single()
        assertEquals(MediaType.VIDEO, item.mediaType)
        assertEquals(14L, item.durationSeconds)
        assertEquals("https://video.twimg.com/ext_tw_video/3003/pu/vid/1280x720/high.mp4", item.directMediaUrl)
        assertFalse(extractor.isAnimatedGifUrl(item.directMediaUrl!!))
    }

    @Test
    fun `detects TweetTombstone as deleted and empty json as age or nsfw gated`() {
        val tombstone = extractor.parseSyndicationJson("""{"__typename":"TweetTombstone"}""", "https://x.com/a/status/1")
        assertEquals(ExtractionErrorCode.DELETED_OR_UNAVAILABLE, (tombstone as ExtractionResult.Failure).error.code)

        val empty = extractor.parseSyndicationJson("{}", "https://x.com/a/status/2")
        assertEquals(ExtractionErrorCode.AGE_OR_NSFW_GATED, (empty as ExtractionResult.Failure).error.code)
        assertTrue(empty.error.suggestCookies)
    }

    @Test
    fun `handles explicit JSON null fields safely`() {
        val json = """
            {
              "id_str": "4004",
              "text": null,
              "user": null,
              "mediaDetails": [
                {
                  "type": "photo",
                  "media_url_https": "https://pbs.twimg.com/media/NullTest.jpg",
                  "original_info": null,
                  "video_info": null
                }
              ]
            }
        """.trimIndent()

        val result = extractor.parseSyndicationJson(json, "https://x.com/u/status/4004")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.IMAGE, preview.mediaType)
        assertEquals("https://pbs.twimg.com/media/NullTest?format=jpg&name=orig", preview.items.single().directMediaUrl)
    }
}
