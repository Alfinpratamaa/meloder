package com.meloder.app.data.local.cookies

import com.meloder.app.domain.model.AppSettings
import com.meloder.app.domain.model.CookieInfo
import com.meloder.app.domain.model.CookieScope
import com.meloder.app.domain.model.Platform
import java.io.File

interface CookieStore {
    suspend fun importCookies(scope: CookieScope, content: String): Result<CookieInfo>
    suspend fun getCookieInfo(scope: CookieScope): CookieInfo
    suspend fun getAllCookieInfo(): List<CookieInfo>
    suspend fun resolveCookieFileFor(platform: Platform, settings: AppSettings): File?
    suspend fun clearCookies(scope: CookieScope)
    suspend fun clearAllCookies()
}
