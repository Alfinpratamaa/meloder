package com.meloder.app.extraction.threads

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadsExtractorTest {

    private val extractor = ThreadsExtractor(OkHttpClient())

    @Test
    fun `canHandle accepts threads net and threads com`() {
        assertTrue(extractor.canHandle("https://www.threads.net/@zuck/post/C9abc"))
        assertTrue(extractor.canHandle("https://www.threads.com/@zuck/post/C9abc"))
        assertTrue(extractor.canHandle("https://www.threads.com/t/C9abc"))
        assertTrue(extractor.canHandle("https://www.threads.net/share/C9abc"))
    }

    @Test
    fun `parses data-sjs mixed carousel without duplicating video poster images`() {
        val html = """
            <html><head></head><body>
            <script type="application/json" data-sjs>
            {
              "thread_items": [
                {
                  "post": {
                    "code": "C9abc",
                    "user": {"username": "zuck", "full_name": "Mark"},
                    "caption": {"text": "Launch photos"},
                    "carousel_media": [
                      {
                        "image_versions2": {
                          "candidates": [
                            {"width": 640, "height": 640, "url": "https://scontent.cdninstagram.com/small.jpg"},
                            {"width": 1080, "height": 1080, "url": "https://scontent.cdninstagram.com/full.jpg"}
                          ]
                        }
                      },
                      {
                        "video_versions": [
                          {"width": 720, "height": 1280, "url": "https://scontent.cdninstagram.com/clip720.mp4"}
                        ],
                        "image_versions2": {
                          "candidates": [
                            {"width": 720, "height": 1280, "url": "https://scontent.cdninstagram.com/poster.jpg"}
                          ]
                        }
                      },
                      {
                        "giphy_media_info": {
                          "images": {
                            "original": {"width": 480, "height": 270, "mp4": "https://media.giphy.com/loop.mp4", "url": "https://media.giphy.com/loop.gif"}
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
            </script>
            </body></html>
        """.trimIndent()

        val result = extractor.parseHtml(html, "https://www.threads.com/@zuck/post/C9abc")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.CAROUSEL, preview.mediaType)
        assertEquals("@zuck", preview.authorHandle)
        assertEquals(3, preview.items.size)
        assertEquals(MediaType.IMAGE, preview.items[0].mediaType)
        assertEquals("https://scontent.cdninstagram.com/full.jpg", preview.items[0].directMediaUrl)
        assertEquals(MediaType.VIDEO, preview.items[1].mediaType)
        assertEquals("https://scontent.cdninstagram.com/clip720.mp4", preview.items[1].directMediaUrl)
        assertEquals(MediaType.GIF, preview.items[2].mediaType)
        assertEquals(listOf(DownloadPreset.GIF_CONVERT, DownloadPreset.GIF_MP4), preview.items[2].supportedPresets)
    }

    @Test
    fun `login wall returns LOGIN_REQUIRED without suggesting cookies`() {
        val html = """<html><body><p>Log in to Threads to see this post.</p></body></html>"""
        val result = extractor.parseHtml(html, "https://www.threads.com/@private/post/XYZ")
        assertTrue(result is ExtractionResult.Failure)
        val error = (result as ExtractionResult.Failure).error
        assertEquals(ExtractionErrorCode.LOGIN_REQUIRED, error.code)
        assertFalse(error.suggestCookies)
    }

    @Test
    fun `handles explicit JSON null caption carousel and giphy fields safely`() {
        val html = """
            <script type="application/json" data-sjs>
            {
              "thread_items": [
                {
                  "post": {
                    "code": "NULLTH",
                    "user": {"username": "tester", "full_name": null},
                    "caption": null,
                    "carousel_media": null,
                    "video_versions": null,
                    "giphy_media_info": null,
                    "image_versions2": {
                      "candidates": [
                        {"width": 1080, "height": 1080, "url": "https://scontent.cdninstagram.com/ok.jpg"}
                      ]
                    }
                  }
                }
              ]
            }
            </script>
        """.trimIndent()

        val result = extractor.parseHtml(html, "https://www.threads.com/@tester/post/NULLTH")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.IMAGE, preview.mediaType)
        assertEquals("https://scontent.cdninstagram.com/ok.jpg", preview.items.single().directMediaUrl)
    }
}
