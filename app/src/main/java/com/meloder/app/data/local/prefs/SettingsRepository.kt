package com.meloder.app.data.local.prefs

import com.meloder.app.domain.model.AppSettings
import com.meloder.app.domain.model.DefaultGifBehavior
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.EngineUpdateChannel
import com.meloder.app.domain.model.Platform
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun getCurrentSettings(): AppSettings
    suspend fun setDefaultVideoPreset(preset: DownloadPreset)
    suspend fun setDefaultAudioPreset(preset: DownloadPreset)
    suspend fun setDefaultGifBehavior(behavior: DefaultGifBehavior)
    suspend fun setMaxConcurrentDownloads(count: Int)
    suspend fun setEngineUpdateChannel(channel: EngineUpdateChannel)
    suspend fun recordEngineVersion(version: String?, updatedAtMillis: Long)
    suspend fun setSharedCookiesEnabled(enabled: Boolean)
    suspend fun setPlatformCookiesEnabled(platform: Platform, enabled: Boolean)
}
