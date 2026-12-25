package com.meloder.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meloder.app.domain.model.AppSettings
import com.meloder.app.domain.model.DefaultGifBehavior
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.EngineUpdateChannel
import com.meloder.app.domain.model.Platform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.meloderSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "meloder_settings",
)

class DataStoreSettingsRepository(
    context: Context,
) : SettingsRepository {

    private val dataStore = context.applicationContext.meloderSettingsDataStore

    override val settings: Flow<AppSettings> = dataStore.data
        .catch { cause ->
            if (cause is IOException) {
                emit(emptyPreferences())
            } else {
                throw cause
            }
        }
        .map(::mapPreferences)

    override suspend fun getCurrentSettings(): AppSettings = settings.first()

    override suspend fun setDefaultVideoPreset(preset: DownloadPreset) {
        if (!preset.isVideo) return
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_VIDEO_PRESET] = preset.name
        }
    }

    override suspend fun setDefaultAudioPreset(preset: DownloadPreset) {
        if (!preset.isAudioOnly) return
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_AUDIO_PRESET] = preset.name
        }
    }

    override suspend fun setDefaultGifBehavior(behavior: DefaultGifBehavior) {
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_GIF_BEHAVIOR] = behavior.name
        }
    }

    override suspend fun setMaxConcurrentDownloads(count: Int) {
        val clamped = count.coerceIn(1, 3)
        dataStore.edit { prefs ->
            prefs[KEY_MAX_CONCURRENT_DOWNLOADS] = clamped
        }
    }

    override suspend fun setEngineUpdateChannel(channel: EngineUpdateChannel) {
        dataStore.edit { prefs ->
            prefs[KEY_ENGINE_UPDATE_CHANNEL] = channel.name
        }
    }

    override suspend fun recordEngineVersion(version: String?, updatedAtMillis: Long) {
        dataStore.edit { prefs ->
            if (version.isNullOrBlank()) {
                prefs.remove(KEY_ENGINE_VERSION)
            } else {
                prefs[KEY_ENGINE_VERSION] = version
            }
            prefs[KEY_ENGINE_LAST_UPDATED_MILLIS] = updatedAtMillis
        }
    }

    override suspend fun setSharedCookiesEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SHARED_COOKIES_ENABLED] = enabled
        }
    }

    override suspend fun setPlatformCookiesEnabled(platform: Platform, enabled: Boolean) {
        if (!platform.supportsCookies) return
        dataStore.edit { prefs ->
            val current = prefs[KEY_ENABLED_COOKIE_PLATFORMS].orEmpty().toMutableSet()
            if (enabled) {
                current += platform.name
            } else {
                current -= platform.name
            }
            prefs[KEY_ENABLED_COOKIE_PLATFORMS] = current
        }
    }

    private fun mapPreferences(prefs: Preferences): AppSettings {
        val videoPreset = prefs[KEY_DEFAULT_VIDEO_PRESET]
            ?.let { name -> DownloadPreset.videoPresets.firstOrNull { it.name == name } }
            ?: DownloadPreset.VIDEO_1080P

        val audioPreset = prefs[KEY_DEFAULT_AUDIO_PRESET]
            ?.let { name -> DownloadPreset.audioPresets.firstOrNull { it.name == name } }
            ?: DownloadPreset.AUDIO_M4A

        val gifBehavior = prefs[KEY_DEFAULT_GIF_BEHAVIOR]
            ?.let { name -> DefaultGifBehavior.entries.firstOrNull { it.name == name } }
            ?: DefaultGifBehavior.CONVERT_TO_GIF

        val maxConcurrent = (prefs[KEY_MAX_CONCURRENT_DOWNLOADS] ?: 2).coerceIn(1, 3)

        val updateChannel = prefs[KEY_ENGINE_UPDATE_CHANNEL]
            ?.let { name -> EngineUpdateChannel.entries.firstOrNull { it.name == name } }
            ?: EngineUpdateChannel.STABLE

        val enabledPlatforms = prefs[KEY_ENABLED_COOKIE_PLATFORMS]
            .orEmpty()
            .mapNotNull { name ->
                Platform.entries.firstOrNull { it.name == name && it.supportsCookies }
            }
            .toSet()

        return AppSettings(
            defaultVideoPreset = videoPreset,
            defaultAudioPreset = audioPreset,
            defaultGifBehavior = gifBehavior,
            maxConcurrentDownloads = maxConcurrent,
            engineUpdateChannel = updateChannel,
            engineVersion = prefs[KEY_ENGINE_VERSION],
            engineLastUpdatedMillis = prefs[KEY_ENGINE_LAST_UPDATED_MILLIS],
            sharedCookiesEnabled = prefs[KEY_SHARED_COOKIES_ENABLED] ?: false,
            enabledCookiePlatforms = enabledPlatforms,
        )
    }

    private companion object {
        val KEY_DEFAULT_VIDEO_PRESET = stringPreferencesKey("default_video_preset")
        val KEY_DEFAULT_AUDIO_PRESET = stringPreferencesKey("default_audio_preset")
        val KEY_DEFAULT_GIF_BEHAVIOR = stringPreferencesKey("default_gif_behavior")
        val KEY_MAX_CONCURRENT_DOWNLOADS = intPreferencesKey("max_concurrent_downloads")
        val KEY_ENGINE_UPDATE_CHANNEL = stringPreferencesKey("engine_update_channel")
        val KEY_ENGINE_VERSION = stringPreferencesKey("engine_version")
        val KEY_ENGINE_LAST_UPDATED_MILLIS = longPreferencesKey("engine_last_updated_millis")
        val KEY_SHARED_COOKIES_ENABLED = booleanPreferencesKey("shared_cookies_enabled")
        val KEY_ENABLED_COOKIE_PLATFORMS = stringSetPreferencesKey("enabled_cookie_platforms")
    }
}
