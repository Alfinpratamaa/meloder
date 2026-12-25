package com.meloder.app.extraction

interface RedirectResolver {
    suspend fun resolve(url: String, maxHops: Int = 5): Result<String>
}
