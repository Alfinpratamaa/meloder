package com.meloder.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.meloder.app.data.local.cookies.CookieStore
import com.meloder.app.data.local.prefs.SettingsRepository
import com.meloder.app.data.update.AppUpdateChecker
import com.meloder.app.domain.model.AppSettings
import com.meloder.app.domain.model.AppUpdateInfo
import com.meloder.app.domain.model.CookieInfo
import com.meloder.app.domain.model.CookieScope
import com.meloder.app.domain.model.DefaultGifBehavior
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.EngineUpdateChannel
import com.meloder.app.domain.model.EngineUpdateResult
import com.meloder.app.domain.model.Platform
import com.meloder.app.engine.EngineManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val cookieInfos: List<CookieInfo> = emptyList(),
    val isUpdatingEngine: Boolean = false,
    val engineUpdateMessage: String? = null,
    val engineUpdateIsError: Boolean = false,
    val isCheckingAppUpdate: Boolean = false,
    val appUpdateInfo: AppUpdateInfo? = null,
    val appUpdateMessage: String? = null,
    val appUpdateIsError: Boolean = false,
    val cookieMessage: String? = null,
    val cookieIsError: Boolean = false,
    val currentAppVersion: String = "0.1.0",
) {
    fun cookieInfoFor(scope: CookieScope): CookieInfo =
        cookieInfos.firstOrNull { it.scope == scope } ?: CookieInfo(scope = scope, exists = false)
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val engineManager: EngineManager,
    private val cookieStore: CookieStore,
    private val appUpdateChecker: AppUpdateChecker,
    private val currentAppVersion: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState(currentAppVersion = currentAppVersion))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { latest ->
                _uiState.update { it.copy(settings = latest) }
            }
        }
        refreshCookieInfo()
        refreshEngineVersion()
    }

    fun setDefaultVideoPreset(preset: DownloadPreset) {
        viewModelScope.launch { settingsRepository.setDefaultVideoPreset(preset) }
    }

    fun setDefaultAudioPreset(preset: DownloadPreset) {
        viewModelScope.launch { settingsRepository.setDefaultAudioPreset(preset) }
    }

    fun setDefaultGifBehavior(behavior: DefaultGifBehavior) {
        viewModelScope.launch { settingsRepository.setDefaultGifBehavior(behavior) }
    }

    fun setMaxConcurrentDownloads(count: Int) {
        viewModelScope.launch { settingsRepository.setMaxConcurrentDownloads(count.coerceIn(1, 3)) }
    }

    fun setEngineUpdateChannel(channel: EngineUpdateChannel) {
        viewModelScope.launch { settingsRepository.setEngineUpdateChannel(channel) }
    }

    fun updateEngine() {
        if (_uiState.value.isUpdatingEngine) return
        val channel = _uiState.value.settings.engineUpdateChannel
        _uiState.update {
            it.copy(
                isUpdatingEngine = true,
                engineUpdateMessage = null,
                engineUpdateIsError = false,
            )
        }
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                engineManager.updateEngine(channel)
            }
            when (result) {
                is EngineUpdateResult.Updated -> {
                    settingsRepository.recordEngineVersion(result.version, System.currentTimeMillis())
                    _uiState.update {
                        it.copy(
                            isUpdatingEngine = false,
                            engineUpdateMessage = "Updated to ${result.version ?: "latest ${channel.displayName}"}",
                            engineUpdateIsError = false,
                        )
                    }
                }
                is EngineUpdateResult.AlreadyUpToDate -> {
                    settingsRepository.recordEngineVersion(result.version, System.currentTimeMillis())
                    _uiState.update {
                        it.copy(
                            isUpdatingEngine = false,
                            engineUpdateMessage = "Already up to date (${result.version ?: channel.displayName}).",
                            engineUpdateIsError = false,
                        )
                    }
                }
                is EngineUpdateResult.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingEngine = false,
                            engineUpdateMessage = result.message.ifBlank {
                                "GitHub API rate limit reached (60 req/hr per IP). Keeping the bundled engine for now."
                            },
                            engineUpdateIsError = true,
                        )
                    }
                }
                is EngineUpdateResult.Failed -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingEngine = false,
                            engineUpdateMessage = result.message.ifBlank { "Engine update failed." },
                            engineUpdateIsError = true,
                        )
                    }
                }
            }
        }
    }

    fun setSharedCookiesEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSharedCookiesEnabled(enabled) }
    }

    fun setPlatformCookiesEnabled(platform: Platform, enabled: Boolean) {
        if (!platform.supportsCookies) return
        viewModelScope.launch { settingsRepository.setPlatformCookiesEnabled(platform, enabled) }
    }

    fun importCookies(scope: CookieScope, content: String) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                cookieStore.importCookies(scope, content)
            }
            result.fold(
                onSuccess = { info ->
                    val label = scopeLabel(scope)
                    _uiState.update {
                        it.copy(
                            cookieMessage = "Imported ${info.cookieCount} cookies for $label.",
                            cookieIsError = false,
                        )
                    }
                    refreshCookieInfo()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            cookieMessage = error.message ?: "Invalid Netscape cookies.txt file.",
                            cookieIsError = true,
                        )
                    }
                },
            )
        }
    }

    fun reportCookieImportError(message: String) {
        _uiState.update {
            it.copy(cookieMessage = message, cookieIsError = true)
        }
    }

    fun clearCookies(scope: CookieScope) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                cookieStore.clearCookies(scope)
            }
            when (scope) {
                is CookieScope.Shared -> settingsRepository.setSharedCookiesEnabled(false)
                is CookieScope.PlatformSpecific -> settingsRepository.setPlatformCookiesEnabled(scope.platform, false)
            }
            _uiState.update {
                it.copy(
                    cookieMessage = "Cleared ${scopeLabel(scope)} cookies.",
                    cookieIsError = false,
                )
            }
            refreshCookieInfo()
        }
    }

    fun checkForAppUpdate() {
        if (_uiState.value.isCheckingAppUpdate) return
        _uiState.update {
            it.copy(
                isCheckingAppUpdate = true,
                appUpdateMessage = null,
                appUpdateIsError = false,
            )
        }
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                appUpdateChecker.checkForUpdate()
            }
            result.fold(
                onSuccess = { info ->
                    _uiState.update {
                        it.copy(
                            isCheckingAppUpdate = false,
                            appUpdateInfo = info,
                            appUpdateMessage = if (info.isUpdateAvailable) {
                                "Update available: ${info.latestVersion}"
                            } else {
                                "You are on the latest version (${info.currentVersion})."
                            },
                            appUpdateIsError = false,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isCheckingAppUpdate = false,
                            appUpdateMessage = error.message ?: "Could not check GitHub releases.",
                            appUpdateIsError = true,
                        )
                    }
                },
            )
        }
    }

    private fun refreshCookieInfo() {
        viewModelScope.launch {
            val infos = withContext(ioDispatcher) {
                cookieStore.getAllCookieInfo()
            }
            _uiState.update { it.copy(cookieInfos = infos) }
        }
    }

    private fun refreshEngineVersion() {
        viewModelScope.launch {
            val version = withContext(ioDispatcher) {
                runCatching { engineManager.getEngineVersion() }.getOrNull()
            }
            if (!version.isNullOrBlank() && version != _uiState.value.settings.engineVersion) {
                settingsRepository.recordEngineVersion(version, System.currentTimeMillis())
            }
        }
    }

    private fun scopeLabel(scope: CookieScope): String = when (scope) {
        is CookieScope.Shared -> "Shared"
        is CookieScope.PlatformSpecific -> scope.platform.displayName
    }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            engineManager: EngineManager,
            cookieStore: CookieStore,
            appUpdateChecker: AppUpdateChecker,
            currentAppVersion: String,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                settingsRepository = settingsRepository,
                engineManager = engineManager,
                cookieStore = cookieStore,
                appUpdateChecker = appUpdateChecker,
                currentAppVersion = currentAppVersion,
            ) as T
        }
    }
}
