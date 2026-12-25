package com.meloder.app.domain

import com.meloder.app.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformSmokeTest {

    @Test
    fun fromHost_recognizesAllSupportedPlatforms() {
        assertEquals(Platform.YOUTUBE, Platform.fromHost("youtube.com"))
        assertEquals(Platform.YOUTUBE, Platform.fromHost("  WWW.YouTube.com.  "))
        assertEquals(Platform.YOUTUBE, Platform.fromHost("youtu.be"))
        assertEquals(Platform.YOUTUBE, Platform.fromHost("music.youtube.com"))

        assertEquals(Platform.TIKTOK, Platform.fromHost("tiktok.com"))
        assertEquals(Platform.TIKTOK, Platform.fromHost("vm.tiktok.com"))
        assertEquals(Platform.TIKTOK, Platform.fromHost("vt.tiktok.com"))

        assertEquals(Platform.INSTAGRAM, Platform.fromHost("instagram.com"))
        assertEquals(Platform.INSTAGRAM, Platform.fromHost("www.instagram.com"))

        assertEquals(Platform.X, Platform.fromHost("x.com"))
        assertEquals(Platform.X, Platform.fromHost("twitter.com"))
        assertEquals(Platform.X, Platform.fromHost("mobile.twitter.com"))
        assertEquals(Platform.X, Platform.fromHost("t.co"))

        assertEquals(Platform.THREADS, Platform.fromHost("threads.com"))
        assertEquals(Platform.THREADS, Platform.fromHost("www.threads.net"))
    }

    @Test
    fun fromHost_returnsNullForUnknownHosts() {
        assertNull(Platform.fromHost("example.com"))
        assertNull(Platform.fromHost("notyoutube.com"))
        assertNull(Platform.fromHost(""))
    }

    @Test
    fun folderNamesAndCookieSupportMatchContract() {
        assertEquals("YouTube", Platform.YOUTUBE.folderName)
        assertEquals("TikTok", Platform.TIKTOK.folderName)
        assertEquals("Instagram", Platform.INSTAGRAM.folderName)
        assertEquals("X", Platform.X.folderName)
        assertEquals("Threads", Platform.THREADS.folderName)

        assertTrue(Platform.YOUTUBE.supportsCookies)
        assertTrue(Platform.TIKTOK.supportsCookies)
        assertTrue(Platform.INSTAGRAM.supportsCookies)
        assertTrue(Platform.X.supportsCookies)
        assertFalse(Platform.THREADS.supportsCookies)
    }

    @Test
    fun fromFolderName_isCaseInsensitive() {
        assertEquals(Platform.YOUTUBE, Platform.fromFolderName("youtube"))
        assertEquals(Platform.TIKTOK, Platform.fromFolderName("TIKTOK"))
        assertEquals(Platform.INSTAGRAM, Platform.fromFolderName("Instagram"))
        assertEquals(Platform.X, Platform.fromFolderName("x"))
        assertEquals(Platform.THREADS, Platform.fromFolderName("threads"))
        assertNull(Platform.fromFolderName("unknown"))
    }
}
