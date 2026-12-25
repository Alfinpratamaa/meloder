package com.meloder.app.extraction.instagram

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaType
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramExtractorTest {

    private val extractor = InstagramExtractor(mockk(), OkHttpClient())

    @Test
    fun `parses embed contextJSON single image post`() {
        val innerJson = """
            {"gql_data":{"shortcode_media":{"shortcode":"C1ABC","is_video":false,"display_url":"https://scontent.cdninstagram.com/img1.jpg","dimensions":{"width":1080,"height":1350},"owner":{"username":"alice","full_name":"Alice"},"edge_media_to_caption":{"edges":[{"node":{"text":"Nice view"}}]}}}}
        """.trimIndent().replace("\"", "\\\"")
        val html = """<html><script>new ServerJS().handle({"contextJSON":"$innerJson"});</script></html>"""

        val result = extractor.parseEmbedHtml(html, "https://www.instagram.com/p/C1ABC/")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.IMAGE, preview.mediaType)
        assertEquals("@alice", preview.authorHandle)
        assertEquals("Nice view", preview.title)
        assertEquals("https://scontent.cdninstagram.com/img1.jpg", preview.items.single().directMediaUrl)
        assertEquals(listOf(DownloadPreset.IMAGE_ORIGINAL), preview.items.single().supportedPresets)
    }

    @Test
    fun `parses mixed video and image carousel preserving slide order`() {
        val html = """
            <script type="application/json" data-sjs>
            {
              "xdt_shortcode_media": {
                "shortcode": "MIX123",
                "owner": {"username": "bob"},
                "edge_media_to_caption": {"edges": [{"node": {"text": "Trip carousel"}}]},
                "edge_sidecar_to_children": {
                  "edges": [
                    {"node": {"is_video": false, "display_url": "https://scontent.cdninstagram.com/s1.jpg", "dimensions": {"width": 1080, "height": 1080}}},
                    {"node": {"is_video": true, "display_url": "https://scontent.cdninstagram.com/s2_thumb.jpg", "video_url": "https://scontent.cdninstagram.com/s2.mp4", "dimensions": {"width": 1080, "height": 1920}}},
                    {"node": {"is_video": false, "display_url": "https://scontent.cdninstagram.com/s3.jpg", "dimensions": {"width": 1080, "height": 1080}}}
                  ]
                }
              }
            }
            </script>
        """.trimIndent()

        val result = extractor.parseEmbedHtml(html, "https://www.instagram.com/p/MIX123/")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.CAROUSEL, preview.mediaType)
        assertEquals(3, preview.items.size)
        assertEquals(MediaType.IMAGE, preview.items[0].mediaType)
        assertEquals(0, preview.items[0].index)
        assertEquals(MediaType.VIDEO, preview.items[1].mediaType)
        assertEquals("https://scontent.cdninstagram.com/s2.mp4", preview.items[1].directMediaUrl)
        assertEquals(MediaType.IMAGE, preview.items[2].mediaType)
        assertEquals(2, preview.items[2].index)
    }

    @Test
    fun `detects login wall on embed html`() {
        val html = """<html><body><form id="loginForm" action="/accounts/login/"></form></body></html>"""
        val result = extractor.parseEmbedHtml(html, "https://www.instagram.com/p/LOCKED/")
        assertTrue(result is ExtractionResult.Failure)
        val error = (result as ExtractionResult.Failure).error
        assertEquals(ExtractionErrorCode.LOGIN_REQUIRED, error.code)
        assertTrue(error.suggestCookies)
    }

    @Test
    fun `stories without cookies immediately return LOGIN_REQUIRED`() = runTest {
        val result = extractor.resolveMedia("https://www.instagram.com/stories/someuser/123456/", cookieFile = null)
        assertTrue(result is ExtractionResult.Failure)
        val error = (result as ExtractionResult.Failure).error
        assertEquals(ExtractionErrorCode.LOGIN_REQUIRED, error.code)
        assertTrue(error.suggestCookies)
    }

    @Test
    fun `handles explicit JSON null sidecar and caption fields safely`() {
        val html = """
            <script type="application/json" data-sjs>
            {
              "xdt_shortcode_media": {
                "shortcode": "NULLIG",
                "is_video": false,
                "display_url": "https://scontent.cdninstagram.com/single.jpg",
                "video_url": null,
                "dimensions": null,
                "owner": {"username": "solo", "full_name": null},
                "edge_media_to_caption": null,
                "edge_sidecar_to_children": null
              }
            }
            </script>
        """.trimIndent()

        val result = extractor.parseEmbedHtml(html, "https://www.instagram.com/p/NULLIG/")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.IMAGE, preview.mediaType)
        assertEquals("https://scontent.cdninstagram.com/single.jpg", preview.items.single().directMediaUrl)
    }
}
