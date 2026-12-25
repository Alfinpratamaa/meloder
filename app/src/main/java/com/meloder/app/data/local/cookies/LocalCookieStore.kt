package com.meloder.app.data.local.cookies

import android.content.Context
import com.meloder.app.domain.model.AppSettings
import com.meloder.app.domain.model.CookieInfo
import com.meloder.app.domain.model.CookieScope
import com.meloder.app.domain.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class ParsedNetscapeCookies(
    val cookieCount: Int,
    val domains: Set<String>,
    val normalizedContent: String,
)

/**
 * Pure-JVM Netscape cookies.txt validator & metadata extractor.
 * Never includes cookie names or values in messages or return fields.
 */
object NetscapeCookieParser {

    private const val HEADER_LINE = "# Netscape HTTP Cookie File"
    private const val HTTP_ONLY_PREFIX = "#HttpOnly_"

    fun parseAndValidate(rawContent: String): Result<ParsedNetscapeCookies> {
        val text = rawContent.removePrefix("\uFEFF")
        if (text.isBlank()) {
            return Result.failure(IllegalArgumentException("Cookie file is empty."))
        }

        val lines = text.lineSequence().map { it.trimEnd('\r') }.toList()
        val hasNetscapeHeader = lines.firstOrNull { it.isNotBlank() }
            ?.let { it.startsWith("# Netscape HTTP Cookie File", ignoreCase = true) ||
                it.startsWith("# HTTP Cookie File", ignoreCase = true) }
            ?: false

        val domains = linkedSetOf<String>()
        val validCookieLines = mutableListOf<String>()

        for (line in lines) {
            if (line.isBlank()) continue

            val isHttpOnly = line.startsWith(HTTP_ONLY_PREFIX)
            if (line.startsWith("#") && !isHttpOnly) continue

            val stripped = if (isHttpOnly) line.removePrefix(HTTP_ONLY_PREFIX) else line
            val fields = stripped.split('\t')
            if (fields.size < 7) {
                if (!hasNetscapeHeader && validCookieLines.isEmpty()) {
                    return Result.failure(
                        IllegalArgumentException(
                            "Invalid format. Export cookies in Netscape cookies.txt format.",
                        ),
                    )
                }
                continue
            }

            val domain = fields[0].trim().lowercase().removePrefix(".")
            val includeSubdomains = fields[1].trim().uppercase()
            val path = fields[2].trim()
            val secure = fields[3].trim().uppercase()
            val expiry = fields[4].trim().toLongOrNull()
            val name = fields[5].trim()

            if (
                domain.isEmpty() ||
                (includeSubdomains != "TRUE" && includeSubdomains != "FALSE") ||
                !path.startsWith("/") ||
                (secure != "TRUE" && secure != "FALSE") ||
                expiry == null ||
                name.isEmpty()
            ) {
                continue
            }

            domains += domain
            validCookieLines += line
        }

        if (validCookieLines.isEmpty()) {
            return Result.failure(
                IllegalArgumentException(
                    "No valid Netscape cookie entries found. Export using a cookies.txt extension.",
                ),
            )
        }

        val normalized = buildString {
            appendLine(HEADER_LINE)
            validCookieLines.forEach { appendLine(it) }
        }

        return Result.success(
            ParsedNetscapeCookies(
                cookieCount = validCookieLines.size,
                domains = domains,
                normalizedContent = normalized,
            ),
        )
    }

    fun inspectDomains(domains: Set<String>, hostOrDomain: String): Boolean {
        val target = hostOrDomain.trim().lowercase().removePrefix(".")
        return domains.any { domain ->
            target == domain || target.endsWith(".$domain")
        }
    }
}

class LocalCookieStore(
    context: Context,
) : CookieStore {

    private val cookiesDir = File(context.applicationContext.filesDir, "cookies")
    private val mutex = Mutex()

    override suspend fun importCookies(
        scope: CookieScope,
        content: String,
    ): Result<CookieInfo> = withContext(Dispatchers.IO) {
        if (scope is CookieScope.PlatformSpecific && !scope.platform.supportsCookies) {
            return@withContext Result.failure(
                IllegalArgumentException("${scope.platform.displayName} does not support cookies."),
            )
        }

        val parsed = NetscapeCookieParser.parseAndValidate(content).getOrElse { error ->
            return@withContext Result.failure(error)
        }

        mutex.withLock {
            runCatching {
                if (!cookiesDir.exists()) cookiesDir.mkdirs()
                val target = fileFor(scope)
                val temp = File(cookiesDir, "${target.name}.tmp")
                temp.writeText(parsed.normalizedContent, Charsets.UTF_8)
                if (!temp.renameTo(target)) {
                    target.writeText(parsed.normalizedContent, Charsets.UTF_8)
                    temp.delete()
                }
                CookieInfo(
                    scope = scope,
                    exists = true,
                    cookieCount = parsed.cookieCount,
                    domains = parsed.domains,
                    importedAtMillis = target.lastModified(),
                )
            }
        }
    }

    override suspend fun getCookieInfo(scope: CookieScope): CookieInfo =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                readCookieInfoLocked(scope)
            }
        }

    override suspend fun getAllCookieInfo(): List<CookieInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val scopes = buildList {
                add(CookieScope.Shared)
                Platform.entries
                    .filter { it.supportsCookies }
                    .forEach { add(CookieScope.PlatformSpecific(it)) }
            }
            scopes.map(::readCookieInfoLocked)
        }
    }

    override suspend fun resolveCookieFileFor(
        platform: Platform,
        settings: AppSettings,
    ): File? = withContext(Dispatchers.IO) {
        if (!platform.supportsCookies) return@withContext null
        mutex.withLock {
            if (platform in settings.enabledCookiePlatforms) {
                val platformFile = fileFor(CookieScope.PlatformSpecific(platform))
                if (platformFile.isFile && platformFile.length() > 0L) {
                    return@withLock platformFile
                }
            }
            if (settings.sharedCookiesEnabled) {
                val sharedFile = fileFor(CookieScope.Shared)
                if (sharedFile.isFile && sharedFile.length() > 0L) {
                    return@withLock sharedFile
                }
            }
            null
        }
    }

    override suspend fun clearCookies(scope: CookieScope) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val file = fileFor(scope)
                if (file.exists()) file.delete()
            }
        }
    }

    override suspend fun clearAllCookies() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                cookiesDir.listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
            }
        }
    }

    private fun readCookieInfoLocked(scope: CookieScope): CookieInfo {
        val file = fileFor(scope)
        if (!file.isFile || file.length() == 0L) {
            return CookieInfo(scope = scope, exists = false)
        }
        val parsed = runCatching {
            NetscapeCookieParser.parseAndValidate(file.readText(Charsets.UTF_8)).getOrNull()
        }.getOrNull()

        return CookieInfo(
            scope = scope,
            exists = true,
            cookieCount = parsed?.cookieCount ?: 0,
            domains = parsed?.domains.orEmpty(),
            importedAtMillis = file.lastModified(),
        )
    }

    private fun fileFor(scope: CookieScope): File = when (scope) {
        CookieScope.Shared -> File(cookiesDir, "shared.txt")
        is CookieScope.PlatformSpecific -> File(
            cookiesDir,
            "${scope.platform.name.lowercase()}.txt",
        )
    }
}
