package com.meloder.app.extraction

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class OkHttpRedirectResolver(
    private val okHttpClient: OkHttpClient,
) : RedirectResolver {

    private val noRedirectClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    override suspend fun resolve(url: String, maxHops: Int): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(maxHops >= 0) { "maxHops must be non-negative" }
            var current = url.toHttpUrlOrNull()
                ?: throw IOException("Invalid URL: $url")
            if (current.scheme != "http" && current.scheme != "https") {
                throw IOException("Unsupported URL scheme: ${current.scheme}")
            }

            val visited = mutableSetOf(current.toString())
            var hops = 0

            while (hops < maxHops) {
                val request = Request.Builder()
                    .url(current)
                    .get()
                    .header("User-Agent", DEFAULT_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Connection", "close")
                    .build()

                val nextUrl = noRedirectClient.newCall(request).execute().use { response ->
                    if (!response.isRedirect) {
                        return@runCatching current.toString()
                    }
                    val location = response.header("Location")?.trim()
                        ?: return@runCatching current.toString()
                    current.resolve(location)
                        ?: throw IOException("Invalid redirect target: $location")
                }

                if (nextUrl.scheme != "http" && nextUrl.scheme != "https") {
                    throw IOException("Blocked redirect to unsupported scheme: ${nextUrl.scheme}")
                }
                if (!visited.add(nextUrl.toString())) {
                    return@runCatching nextUrl.toString()
                }
                current = nextUrl
                hops++
            }

            current.toString()
        }
    }

    private companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
