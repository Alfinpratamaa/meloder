package com.meloder.app.engine

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.Platform

/**
 * Pure-JVM yt-dlp CLI flag builder.
 *
 * Note: youtubedl-android 0.18.1 automatically injects `--js-runtimes quickjs:<path>`
 * and `--ffmpeg-location <path>` inside YoutubeDL.executeImpl(), so we must NOT
 * duplicate those flags here.
 */
object YtDlpOptionsBuilder {

    fun buildFormatArgs(
        preset: DownloadPreset,
        platform: Platform,
    ): List<Pair<String, String?>> {
        val args = mutableListOf<Pair<String, String?>>()
        when (preset) {
            DownloadPreset.VIDEO_BEST -> {
                args += "-f" to videoSelector(maxHeight = null)
                args += "--merge-output-format" to "mp4"
            }

            DownloadPreset.VIDEO_1080P -> {
                args += "-f" to videoSelector(maxHeight = 1080)
                args += "--merge-output-format" to "mp4"
            }

            DownloadPreset.VIDEO_720P -> {
                args += "-f" to videoSelector(maxHeight = 720)
                args += "--merge-output-format" to "mp4"
            }

            DownloadPreset.VIDEO_480P -> {
                args += "-f" to videoSelector(maxHeight = 480)
                args += "--merge-output-format" to "mp4"
            }

            DownloadPreset.AUDIO_M4A -> {
                args += "-f" to "bestaudio[ext=m4a]/bestaudio"
                args += "-x" to null
                args += "--audio-format" to "m4a"
                args += "--audio-quality" to "0"
            }

            DownloadPreset.AUDIO_MP3 -> {
                args += "-f" to "bestaudio/best"
                args += "-x" to null
                args += "--audio-format" to "mp3"
                args += "--audio-quality" to "0"
            }

            DownloadPreset.GIF_MP4,
            DownloadPreset.GIF_CONVERT -> {
                args += "-f" to "best[ext=mp4]/bestvideo[ext=mp4]+bestaudio/best"
                args += "--merge-output-format" to "mp4"
            }

            DownloadPreset.IMAGE_ORIGINAL -> {
                args += "-f" to "best"
            }
        }

        if (platform == Platform.YOUTUBE && preset.isVideo) {
            args += "--remux-video" to "mp4"
        }

        return args
    }

    fun buildCommonArgs(
        platform: Platform,
        cookieFilePath: String?,
        playlistIndex: Int?,
        engineVersion: String?,
        forMetadataOnly: Boolean,
    ): List<Pair<String, String?>> {
        val args = mutableListOf<Pair<String, String?>>()
        args += "--no-color" to null
        args += "--no-mtime" to null

        if (forMetadataOnly) {
            args += "--no-progress" to null
            args += "--no-warnings" to null
        } else {
            args += "--newline" to null
            args += "--restrict-filenames" to null
        }

        if (playlistIndex != null && playlistIndex > 0) {
            args += "--playlist-items" to playlistIndex.toString()
        } else if (!forMetadataOnly) {
            args += "--no-playlist" to null
        }

        if (!cookieFilePath.isNullOrBlank()) {
            args += "--cookies" to cookieFilePath
        }

        if (platform == Platform.YOUTUBE && supportsEjsRemoteComponents(engineVersion)) {
            args += "--remote-components" to "ejs:github"
        }

        return args
    }

    /**
     * yt-dlp introduced `--remote-components ejs:github` in 2025.11.12.
     * Guarding on version prevents `no such option` failures on older bundled binaries.
     */
    fun supportsEjsRemoteComponents(version: String?): Boolean {
        if (version.isNullOrBlank()) return false
        val match = VERSION_DATE_REGEX.find(version) ?: return false
        val year = match.groupValues[1].toIntOrNull() ?: return false
        val month = match.groupValues[2].toIntOrNull() ?: return false
        val day = match.groupValues[3].toIntOrNull() ?: return false
        val tuple = Triple(year, month, day)
        val min = Triple(2025, 11, 12)
        return when {
            tuple.first != min.first -> tuple.first > min.first
            tuple.second != min.second -> tuple.second > min.second
            else -> tuple.third >= min.third
        }
    }

    private fun videoSelector(maxHeight: Int?): String {
        val h = if (maxHeight != null) "[height<=$maxHeight]" else ""
        return listOf(
            "bestvideo$h[vcodec^=avc1][ext=mp4]+bestaudio[acodec^=mp4a][ext=m4a]",
            "bestvideo$h[ext=mp4]+bestaudio[ext=m4a]",
            "best$h[ext=mp4]",
            "bestvideo$h+bestaudio",
            "best$h",
            "best",
        ).joinToString("/")
    }

    private val VERSION_DATE_REGEX = Regex("""(\d{4})\.(\d{2})\.(\d{2})""")
}
