package com.meloder.app.extraction

import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaPreview
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class ExtractorRegistryTest {

    @Test
    fun `resolves instagram share redirect before dispatching and forwards cookies`() = runTest {
        val resolver = mockk<RedirectResolver>()
        val igExtractor = mockk<PlatformExtractor>()
        val expectedCookie = File("/tmp/ig_cookies.txt")

        every { igExtractor.platform } returns Platform.INSTAGRAM
        every { igExtractor.canHandle("https://www.instagram.com/reel/AbC123/") } returns true
        coEvery { resolver.resolve("https://www.instagram.com/share/reel/xyz/", any()) } returns
            Result.success("https://www.instagram.com/reel/AbC123/?igsh=123")
        coEvery { igExtractor.resolveMedia("https://www.instagram.com/reel/AbC123/", expectedCookie) } returns
            ExtractionResult.Success(
                MediaPreview(
                    platform = Platform.INSTAGRAM,
                    sourceUrl = "https://www.instagram.com/reel/AbC123/",
                    title = "Reel",
                    mediaType = MediaType.VIDEO,
                    items = emptyList(),
                ),
            )

        val registry = ExtractorRegistry(listOf(igExtractor), resolver)
        val result = registry.resolve(
            rawUrl = "https://www.instagram.com/share/reel/xyz/",
            cookieFileProvider = { platform -> if (platform == Platform.INSTAGRAM) expectedCookie else null },
        )

        assertTrue(result is ExtractionResult.Success)
        assertEquals("https://www.instagram.com/share/reel/xyz/", (result as ExtractionResult.Success).preview.sourceUrl)
        coVerify(exactly = 1) { igExtractor.resolveMedia("https://www.instagram.com/reel/AbC123/", expectedCookie) }
    }

    @Test
    fun `never passes cookies to threads and falls back directly when threads redirect fails`() = runTest {
        val resolver = mockk<RedirectResolver>()
        val threadsExtractor = mockk<PlatformExtractor>()

        every { threadsExtractor.platform } returns Platform.THREADS
        every { threadsExtractor.canHandle("https://www.threads.com/share/Code123") } returns true
        coEvery { resolver.resolve(any(), any()) } returns Result.failure(IOException("timeout"))
        coEvery { threadsExtractor.resolveMedia("https://www.threads.com/share/Code123", null) } returns
            ExtractionResult.Success(
                MediaPreview(
                    platform = Platform.THREADS,
                    sourceUrl = "https://www.threads.com/share/Code123",
                    title = "Threads post",
                    mediaType = MediaType.IMAGE,
                    items = emptyList(),
                ),
            )

        var cookieRequested = false
        val registry = ExtractorRegistry(listOf(threadsExtractor), resolver)
        val result = registry.resolve(
            rawUrl = "https://www.threads.net/share/Code123",
            cookieFileProvider = {
                cookieRequested = true
                File("/tmp/should_not_use.txt")
            },
        )

        assertTrue(result is ExtractionResult.Success)
        assertEquals(false, cookieRequested)
        coVerify(exactly = 1) { threadsExtractor.resolveMedia("https://www.threads.com/share/Code123", null) }
    }

    @Test
    fun `rejects unknown host and tco pointing to unsupported site`() = runTest {
        val resolver = mockk<RedirectResolver>()
        coEvery { resolver.resolve("https://t.co/xyz", any()) } returns Result.success("https://example.org/article")

        val registry = ExtractorRegistry(emptyList(), resolver)

        val unknown = registry.resolve("https://example.com/foo")
        assertTrue(unknown is ExtractionResult.Failure)
        assertEquals(ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA, (unknown as ExtractionResult.Failure).error.code)

        val badShort = registry.resolve("https://t.co/xyz")
        assertTrue(badShort is ExtractionResult.Failure)
        assertEquals(ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA, (badShort as ExtractionResult.Failure).error.code)
    }

    @Test
    fun `rejects unsupported subpaths cleanly`() = runTest {
        val registry = ExtractorRegistry(emptyList(), mockk())
        val playlist = registry.resolve("https://www.youtube.com/playlist?list=PL123")
        assertTrue(playlist is ExtractionResult.Failure)
        assertEquals(ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA, (playlist as ExtractionResult.Failure).error.code)
    }
}
