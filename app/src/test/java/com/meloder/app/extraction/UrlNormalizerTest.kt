package com.meloder.app.extraction

import com.meloder.app.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlNormalizerTest {

    @Test
    fun `extractUrls finds links in shared text and multi-line paste without duplicates`() {
        val shared = """
            Check this out: https://youtu.be/dQw4w9WgXcQ?si=abc123!
            Also look at https://www.instagram.com/reel/CxYZ123_4/?igsh=foo,
            and https://youtu.be/dQw4w9WgXcQ?si=abc123
            threads.net/@zuck/post/C9abcDEF123
        """.trimIndent()

        val urls = UrlNormalizer.extractUrls(shared)
        assertEquals(3, urls.size)
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=abc123", urls[0])
        assertEquals("https://www.instagram.com/reel/CxYZ123_4/?igsh=foo", urls[1])
        assertEquals("https://www.threads.com/@zuck/post/C9abcDEF123", urls[2])
    }

    @Test
    fun `youtube variants normalize to canonical urls`() {
        val watch = UrlNormalizer.matchCanonicalUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123&t=42s#top")
        assertNotNull(watch)
        assertEquals(Platform.YOUTUBE, watch!!.platform)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", watch.canonicalUrl)
        assertEquals("dQw4w9WgXcQ", watch.contentId)
        assertEquals(UrlMediaHint.VIDEO, watch.mediaHint)

        val short = UrlNormalizer.matchCanonicalUrl("https://youtu.be/dQw4w9WgXcQ?si=share")
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", short?.canonicalUrl)

        val music = UrlNormalizer.matchCanonicalUrl("https://music.youtube.com/watch?v=abcDEF12345&si=1")
        assertEquals(Platform.YOUTUBE, music?.platform)
        assertEquals("https://www.youtube.com/watch?v=abcDEF12345", music?.canonicalUrl)

        val shorts = UrlNormalizer.matchCanonicalUrl("https://www.youtube.com/shorts/abcDEF12345?feature=share")
        assertEquals(UrlMediaHint.SHORT, shorts?.mediaHint)
        assertEquals("https://www.youtube.com/shorts/abcDEF12345", shorts?.canonicalUrl)

        val live = UrlNormalizer.matchCanonicalUrl("https://www.youtube.com/live/abcDEF12345")
        assertEquals(UrlMediaHint.LIVE, live?.mediaHint)

        val embed = UrlNormalizer.matchCanonicalUrl("https://www.youtube.com/embed/abcDEF12345")
        assertEquals("https://www.youtube.com/watch?v=abcDEF12345", embed?.canonicalUrl)

        val playlist = UrlNormalizer.matchCanonicalUrl("https://www.youtube.com/playlist?list=PL12345")
        assertTrue(playlist!!.isUnsupported)
    }

    @Test
    fun `tiktok variants detect video photo short links and live`() {
        val video = UrlNormalizer.matchCanonicalUrl("https://www.tiktok.com/@creator/video/7345678901234567890?is_from_webapp=1")
        assertEquals(Platform.TIKTOK, video?.platform)
        assertEquals(UrlMediaHint.VIDEO, video?.mediaHint)
        assertEquals("https://www.tiktok.com/@creator/video/7345678901234567890", video?.canonicalUrl)

        val photo = UrlNormalizer.matchCanonicalUrl("https://www.tiktok.com/@creator/photo/7345678901234567890?_t=abc")
        assertEquals(UrlMediaHint.PHOTO_OR_SLIDESHOW, photo?.mediaHint)
        assertEquals("https://www.tiktok.com/@creator/photo/7345678901234567890", photo?.canonicalUrl)

        val mobile = UrlNormalizer.matchCanonicalUrl("https://m.tiktok.com/v/7345678901234567890.html")
        assertEquals("https://www.tiktok.com/video/7345678901234567890", mobile?.canonicalUrl)

        assertTrue(UrlNormalizer.normalize("https://vm.tiktok.com/ZMj123abc/")!!.needsRedirectResolution)
        assertTrue(UrlNormalizer.normalize("https://vt.tiktok.com/ZSj123abc/")!!.needsRedirectResolution)
        assertTrue(UrlNormalizer.normalize("https://www.tiktok.com/t/ZT8abc123/")!!.needsRedirectResolution)

        assertTrue(UrlNormalizer.matchCanonicalUrl("https://www.tiktok.com/@creator/live")!!.isUnsupported)
    }

    @Test
    fun `instagram variants handle posts reels stories share links and audio subpath`() {
        val post = UrlNormalizer.matchCanonicalUrl("https://www.instagram.com/p/C1AbCdEfGh/?img_index=2&igsh=xyz")
        assertEquals(Platform.INSTAGRAM, post?.platform)
        assertEquals(UrlMediaHint.POST, post?.mediaHint)
        assertEquals("https://www.instagram.com/p/C1AbCdEfGh/", post?.canonicalUrl)

        val reel = UrlNormalizer.matchCanonicalUrl("https://instagram.com/user/reel/C1AbCdEfGh/")
        assertEquals(UrlMediaHint.REEL, reel?.mediaHint)
        assertEquals("https://www.instagram.com/reel/C1AbCdEfGh/", reel?.canonicalUrl)

        val reelsPlural = UrlNormalizer.matchCanonicalUrl("https://www.instagram.com/reels/C1AbCdEfGh/")
        assertEquals("https://www.instagram.com/reel/C1AbCdEfGh/", reelsPlural?.canonicalUrl)

        val tv = UrlNormalizer.matchCanonicalUrl("https://www.instagram.com/tv/C1AbCdEfGh/")
        assertEquals(UrlMediaHint.VIDEO, tv?.mediaHint)

        val story = UrlNormalizer.matchCanonicalUrl("https://www.instagram.com/stories/someuser/3123456789/")
        assertEquals(UrlMediaHint.STORY, story?.mediaHint)
        assertEquals("https://www.instagram.com/stories/someuser/3123456789/", story?.canonicalUrl)

        val share = UrlNormalizer.normalize("https://www.instagram.com/share/reel/BAB123xyz/")
        assertTrue(share!!.needsRedirectResolution)
        assertEquals(Platform.INSTAGRAM, share.platform)

        val audio = UrlNormalizer.matchCanonicalUrl("https://www.instagram.com/reels/audio/123456789/")
        assertTrue(audio!!.isUnsupported)

        val deepLink = UrlNormalizer.matchCanonicalUrl("instagram://media?id=123456_789")
        assertEquals(Platform.INSTAGRAM, deepLink?.platform)
        assertEquals("123456_789", deepLink?.contentId)
    }

    @Test
    fun `x variants normalize twitter mobile web photo video tco and reject spaces`() {
        val status = UrlNormalizer.matchCanonicalUrl("https://mobile.twitter.com/jack/status/20?s=20&t=abc")
        assertEquals(Platform.X, status?.platform)
        assertEquals("https://x.com/jack/status/20", status?.canonicalUrl)
        assertEquals("20", status?.contentId)
        assertEquals(UrlMediaHint.STATUS, status?.mediaHint)

        val photoStatus = UrlNormalizer.matchCanonicalUrl("https://x.com/user/status/1234567890/photo/2")
        assertEquals(UrlMediaHint.PHOTO_OR_SLIDESHOW, photoStatus?.mediaHint)
        assertEquals("https://x.com/user/status/1234567890", photoStatus?.canonicalUrl)

        val videoStatus = UrlNormalizer.matchCanonicalUrl("https://x.com/i/web/status/1234567890/video/1")
        assertEquals(UrlMediaHint.VIDEO, videoStatus?.mediaHint)
        assertEquals("https://x.com/i/web/status/1234567890", videoStatus?.canonicalUrl)

        val tco = UrlNormalizer.normalize("https://t.co/AbCdEf123")
        assertEquals(Platform.X, tco?.platform)
        assertTrue(tco!!.needsRedirectResolution)

        assertTrue(UrlNormalizer.matchCanonicalUrl("https://x.com/i/spaces/1abcDEF")!!.isUnsupported)
    }

    @Test
    fun `threads normalizes net to com and flags t and share for redirect`() {
        val netPost = UrlNormalizer.normalize("https://www.threads.net/@zuck/post/C9abcDEF?xmt=123")
        assertEquals(Platform.THREADS, netPost?.platform)
        assertEquals("www.threads.com", netPost?.host)
        assertFalse(netPost!!.needsRedirectResolution)

        val match = UrlNormalizer.matchCanonicalUrl("https://www.threads.net/@zuck/post/C9abcDEF/embed?slof=1")
        assertEquals("https://www.threads.com/@zuck/post/C9abcDEF", match?.canonicalUrl)
        assertEquals("C9abcDEF", match?.contentId)

        assertTrue(UrlNormalizer.normalize("https://www.threads.net/t/C9abcDEF")!!.needsRedirectResolution)
        assertTrue(UrlNormalizer.normalize("https://www.threads.com/share/C9abcDEF")!!.needsRedirectResolution)
    }

    @Test
    fun `unknown and invalid urls handled safely`() {
        assertNull(UrlNormalizer.normalize("   "))
        assertNull(UrlNormalizer.normalize("ftp://example.com/file"))
        assertNull(UrlNormalizer.normalize("https://example.com/video")!!.platform)
        assertNull(UrlNormalizer.matchCanonicalUrl("https://example.com/video"))
    }
}
