package com.meloder.app.extraction

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.Response
import java.io.ByteArrayOutputStream

internal fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

internal fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

internal fun JsonElement?.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

internal fun JsonElement?.asIntOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull

internal fun JsonElement?.asLongOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull

internal fun JsonElement?.asBooleanOrNull(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

internal object HtmlParseUtils {

    const val DEFAULT_MAX_BODY_BYTES: Int = 4 * 1024 * 1024 // 4 MiB safety cap for low-RAM devices
    private const val READ_BUFFER_BYTES: Int = 8 * 1024

    fun readBoundedBody(response: Response, maxBytes: Int = DEFAULT_MAX_BODY_BYTES): String {
        val body = response.body
        val contentLength = body.contentLength()
        val initialCapacity = when {
            contentLength in 1..maxBytes.toLong() -> contentLength.toInt()
            else -> READ_BUFFER_BYTES
        }
        val output = ByteArrayOutputStream(initialCapacity)
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var total = 0
        body.byteStream().use { input ->
            while (total < maxBytes) {
                val toRead = minOf(buffer.size, maxBytes - total)
                val read = input.read(buffer, 0, toRead)
                if (read == -1) break
                output.write(buffer, 0, read)
                total += read
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private val numericEntityRegex = Regex("""&#(\d+);""")
    private val hexEntityRegex = Regex("""&#[xX]([0-9A-Fa-f]+);""")
    private val metaPropertyRegex = Regex(
        """<meta\s+[^>]*?(?:property|name)\s*=\s*["']([^"']+)["'][^>]*?content\s*=\s*["']([^"']*)["'][^>]*?/?>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val metaPropertyReversedRegex = Regex(
        """<meta\s+[^>]*?content\s*=\s*["']([^"']*)["'][^>]*?(?:property|name)\s*=\s*["']([^"']+)["'][^>]*?/?>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    fun decodeHtmlEntities(input: String): String {
        var result = input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        result = numericEntityRegex.replace(result) { match ->
            val codePoint = match.groupValues[1].toIntOrNull()
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
        result = hexEntityRegex.replace(result) { match ->
            val codePoint = match.groupValues[1].toIntOrNull(16)
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
        return result
    }

    fun extractMetaTags(html: String): Map<String, String> {
        val tags = linkedMapOf<String, String>()
        metaPropertyRegex.findAll(html).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val value = decodeHtmlEntities(match.groupValues[2])
            if (key !in tags && value.isNotBlank()) {
                tags[key] = value
            }
        }
        metaPropertyReversedRegex.findAll(html).forEach { match ->
            val value = decodeHtmlEntities(match.groupValues[1])
            val key = match.groupValues[2].lowercase()
            if (key !in tags && value.isNotBlank()) {
                tags[key] = value
            }
        }
        return tags
    }
}
