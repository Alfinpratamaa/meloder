package com.meloder.app.extraction.tiktok

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionEngine
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import com.meloder.app.engine.YtDlpRunner
import com.meloder.app.engine.YtDlpVideoMetadata
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokExtractorTest {

    private val extractor = TikTokExtractor(mockk(), OkHttpClient())

    @Test
    fun `parses photo slideshow rehydration json with images and audio track`() {
        val html = """
            <html><head></head><body>
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
            {
              "__DEFAULT_SCOPE__": {
                "webapp.video-detail": {
                  "statusCode": 0,
                  "itemInfo": {
                    "itemStruct": {
                      "id": "7345678901234567890",
                      "desc": "Sunset dump",
                      "author": {"uniqueId": "photouser", "nickname": "Photo User"},
                      "imagePost": {
                        "images": [
                          {"imageURL": {"urlList": ["https://p16.tiktokcdn.com/slide1.jpeg"]}, "imageWidth": 1080, "imageHeight": 1920},
                          {"imageURL": {"urlList": ["https://p16.tiktokcdn.com/slide2.webp"]}, "imageWidth": 1080, "imageHeight": 1920}
                        ]
                      },
                      "music": {
                        "title": "Chill Beat",
                        "playUrl": "https://sf16.tiktokcdn.com/audio.mp3",
                        "duration": 18
                      }
                    }
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        val result = extractor.parseUniversalData(html, "https://www.tiktok.com/@photouser/photo/7345678901234567890")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.CAROUSEL, preview.mediaType)
        assertEquals("@photouser", preview.authorHandle)
        assertEquals(3, preview.items.size)
        assertEquals(MediaType.IMAGE, preview.items[0].mediaType)
        assertEquals(MediaType.IMAGE, preview.items[1].mediaType)
        assertEquals(MediaType.AUDIO, preview.items[2].mediaType)
        assertEquals("https://www.tiktok.com/", preview.items[0].requestHeaders["Referer"])
        assertEquals(ExtractionEngine.DIRECT_HTTP, preview.items[0].extractionEngine)
        assertEquals(listOf(DownloadPreset.AUDIO_MP3), preview.items[2].supportedPresets)
    }

    @Test
    fun `parses video fallback rehydration json and prefers playAddr`() {
        val html = """
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
            {
              "__DEFAULT_SCOPE__": {
                "webapp.video-detail": {
                  "statusCode": 0,
                  "itemInfo": {
                    "itemStruct": {
                      "id": "123",
                      "desc": "Dance clip",
                      "author": {"uniqueId": "dancer", "nickname": "Dancer"},
                      "video": {
                        "playAddr": "https://v16.tiktokcdn.com/nowm.mp4",
                        "downloadAddr": "https://v16.tiktokcdn.com/wm.mp4",
                        "cover": "https://p16.tiktokcdn.com/cover.jpg",
                        "duration": 15,
                        "width": 720,
                        "height": 1280
                      }
                    }
                  }
                }
              }
            }
            </script>
        """.trimIndent()

        val result = extractor.parseUniversalData(html, "https://www.tiktok.com/@dancer/video/123")
        assertTrue(result is ExtractionResult.Success)
        val item = (result as ExtractionResult.Success).preview.items.single()
        assertEquals(MediaType.VIDEO, item.mediaType)
        assertEquals("https://v16.tiktokcdn.com/nowm.mp4", item.directMediaUrl)
        assertEquals("https://www.tiktok.com/", item.requestHeaders["Referer"])
    }

    @Test
    fun `maps tiktok status codes 10204 and 10222`() {
        val deletedHtml = """
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
            {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"statusCode":10204,"statusMsg":"item doesn't exist"}}}
            </script>
        """.trimIndent()
        val deleted = extractor.parseUniversalData(deletedHtml, "https://www.tiktok.com/@a/video/1")
        assertEquals(ExtractionErrorCode.DELETED_OR_UNAVAILABLE, (deleted as ExtractionResult.Failure).error.code)

        val rateHtml = """
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
            {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"statusCode":10222,"statusMsg":"captcha"}}}
            </script>
        """.trimIndent()
        val rate = extractor.parseUniversalData(rateHtml, "https://www.tiktok.com/@a/video/1")
        assertEquals(ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK, (rate as ExtractionResult.Failure).error.code)
    }

    @Test
    fun `video link uses yt-dlp runner when available`() = runTest {
        val runner = mockk<YtDlpRunner>()
        coEvery { runner.fetchMetadata("https://www.tiktok.com/@user/video/999", Platform.TIKTOK, null, any()) } returns
            Result.success(
                YtDlpVideoMetadata(
                    id = "999",
                    title = "Clip",
                    uploader = "User",
                    uploaderId = "user",
                    durationSeconds = 12L,
                ),
            )

        val result = TikTokExtractor(runner, OkHttpClient())
            .resolveMedia("https://www.tiktok.com/@user/video/999")
        assertTrue(result is ExtractionResult.Success)
        assertEquals(ExtractionEngine.YTDLP, (result as ExtractionResult.Success).preview.items.single().extractionEngine)
    }

    @Test
    fun `handles explicit JSON null fields without crashing`() {
        val html = """
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
            {
              "__DEFAULT_SCOPE__": {
                "webapp.video-detail": {
                  "statusCode": 0,
                  "statusMsg": null,
                  "itemInfo": {
                    "itemStruct": {
                      "id": "456",
                      "desc": null,
                      "author": {"uniqueId": "nulltest", "nickname": null},
                      "imagePost": null,
                      "video": {
                        "playAddr": "https://v16.tiktokcdn.com/clip.mp4",
                        "downloadAddr": null,
                        "cover": null,
                        "bitrateInfo": null
                      }
                    }
                  }
                }
              }
            }
            </script>
        """.trimIndent()

        val result = extractor.parseUniversalData(html, "https://www.tiktok.com/@nulltest/video/456")
        assertTrue(result is ExtractionResult.Success)
        val preview = (result as ExtractionResult.Success).preview
        assertEquals(MediaType.VIDEO, preview.mediaType)
        assertEquals("https://v16.tiktokcdn.com/clip.mp4", preview.items.single().directMediaUrl)
    }
}
