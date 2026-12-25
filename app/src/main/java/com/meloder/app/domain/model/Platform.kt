package com.meloder.app.domain.model

enum class Platform(
    val displayName: String,
    val folderName: String,
    val cookieDomain: String,
    val supportsCookies: Boolean,
    val knownHosts: Set<String>,
) {
    YOUTUBE(
        displayName = "YouTube",
        folderName = "YouTube",
        cookieDomain = "youtube.com",
        supportsCookies = true,
        knownHosts = setOf(
            "youtube.com",
            "www.youtube.com",
            "m.youtube.com",
            "music.youtube.com",
            "youtu.be",
        ),
    ),
    TIKTOK(
        displayName = "TikTok",
        folderName = "TikTok",
        cookieDomain = "tiktok.com",
        supportsCookies = true,
        knownHosts = setOf(
            "tiktok.com",
            "www.tiktok.com",
            "m.tiktok.com",
            "vm.tiktok.com",
            "vt.tiktok.com",
        ),
    ),
    INSTAGRAM(
        displayName = "Instagram",
        folderName = "Instagram",
        cookieDomain = "instagram.com",
        supportsCookies = true,
        knownHosts = setOf(
            "instagram.com",
            "www.instagram.com",
            "m.instagram.com",
        ),
    ),
    X(
        displayName = "X",
        folderName = "X",
        cookieDomain = "x.com",
        supportsCookies = true,
        knownHosts = setOf(
            "x.com",
            "www.x.com",
            "mobile.x.com",
            "m.x.com",
            "twitter.com",
            "www.twitter.com",
            "mobile.twitter.com",
            "m.twitter.com",
            "t.co",
        ),
    ),
    THREADS(
        displayName = "Threads",
        folderName = "Threads",
        cookieDomain = "threads.com",
        supportsCookies = false,
        knownHosts = setOf(
            "threads.com",
            "www.threads.com",
            "threads.net",
            "www.threads.net",
        ),
    );

    companion object {
        fun fromHost(host: String): Platform? {
            val normalized = host.trim().lowercase().removeSuffix(".")
            return entries.firstOrNull { normalized in it.knownHosts }
        }

        fun fromFolderName(name: String): Platform? =
            entries.firstOrNull {
                it.folderName.equals(name, ignoreCase = true) ||
                    it.name.equals(name, ignoreCase = true)
            }
    }
}
