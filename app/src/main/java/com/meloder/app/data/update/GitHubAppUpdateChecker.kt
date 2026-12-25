package com.meloder.app.data.update

import com.meloder.app.domain.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Pure-JVM semantic version comparator supporting optional `v` prefix and prerelease tags.
 */
object SemVerComparator {

    private val SEMVER_REGEX = Regex("""^[vV]?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.\-]+))?(?:\+[0-9A-Za-z.\-]+)?$""")

    data class ParsedVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val preRelease: List<String>,
    )

    fun parse(raw: String): ParsedVersion? {
        val match = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        val patch = match.groupValues[3].toIntOrNull() ?: 0
        val pre = match.groupValues[4]
            .takeIf { it.isNotBlank() }
            ?.split('.')
            .orEmpty()
        return ParsedVersion(major, minor, patch, pre)
    }

    /** Returns >0 if [candidate] is newer than [current], 0 if equal, <0 if older. */
    fun compare(candidate: String, current: String): Int {
        val a = parse(candidate)
        val b = parse(current)
        if (a == null || b == null) return 0

        if (a.major != b.major) return a.major.compareTo(b.major)
        if (a.minor != b.minor) return a.minor.compareTo(b.minor)
        if (a.patch != b.patch) return a.patch.compareTo(b.patch)

        // Stable release > prerelease of same core version
        if (a.preRelease.isEmpty() && b.preRelease.isEmpty()) return 0
        if (a.preRelease.isEmpty()) return 1
        if (b.preRelease.isEmpty()) return -1

        val maxLen = maxOf(a.preRelease.size, b.preRelease.size)
        for (i in 0 until maxLen) {
            val ai = a.preRelease.getOrNull(i) ?: return -1
            val bi = b.preRelease.getOrNull(i) ?: return 1
            val an = ai.toIntOrNull()
            val bn = bi.toIntOrNull()
            val cmp = when {
                an != null && bn != null -> an.compareTo(bn)
                an != null -> -1 // numeric identifiers have lower precedence than non-numeric
                bn != null -> 1
                else -> ai.compareTo(bi)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0
}

class GitHubAppUpdateChecker(
    private val okHttpClient: OkHttpClient,
    private val currentVersion: String,
    private val repoSlug: String = AppUpdateChecker.DEFAULT_REPO_SLUG,
) : AppUpdateChecker {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun checkForUpdate(): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        val apiUrl = "https://api.github.com/repos/$repoSlug/releases/latest"
        val releasesPageUrl = "https://github.com/$repoSlug/releases"
        val request = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Meloder-Android")
            .build()

        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> {
                        return@withContext Result.success(
                            AppUpdateInfo(
                                currentVersion = currentVersion,
                                latestVersion = currentVersion,
                                isUpdateAvailable = false,
                                releaseUrl = releasesPageUrl,
                                releaseNotes = null,
                            ),
                        )
                    }

                    403, 429 -> {
                        throw IOException("GitHub API rate limit reached. Try again later.")
                    }

                    !in 200..299 -> {
                        throw IOException("Update check failed (HTTP ${response.code}).")
                    }
                }

                val body = readBoundedBody(response.body.byteStream(), MAX_RESPONSE_BYTES)
                val obj = json.parseToJsonElement(body) as? JsonObject
                    ?: throw IOException("Unexpected update check response format.")
                val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: return@withContext Result.success(
                        AppUpdateInfo(
                            currentVersion = currentVersion,
                            latestVersion = currentVersion,
                            isUpdateAvailable = false,
                            releaseUrl = releasesPageUrl,
                        ),
                    )
                val htmlUrl = (obj["html_url"] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.startsWith("https://") }
                    ?: releasesPageUrl
                val notes = (obj["body"] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.isNotBlank() }

                val cleanTag = tag.removePrefix("v").removePrefix("V")
                AppUpdateInfo(
                    currentVersion = currentVersion,
                    latestVersion = cleanTag,
                    isUpdateAvailable = SemVerComparator.isNewer(tag, currentVersion),
                    releaseUrl = htmlUrl,
                    releaseNotes = notes,
                )
            }
        }
    }

    private fun readBoundedBody(
        input: java.io.InputStream,
        maxBytes: Int,
    ): String {
        input.use { stream ->
            val out = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Update check response exceeded $maxBytes bytes.")
                }
                out.write(buffer, 0, read)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 512 * 1024
    }
}
