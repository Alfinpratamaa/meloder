package com.meloder.app.di

import com.meloder.app.data.local.cookies.CookieStore
import com.meloder.app.data.local.prefs.SettingsRepository
import com.meloder.app.data.repository.DownloadRepository
import com.meloder.app.data.storage.MediaStoreWriter
import com.meloder.app.data.update.AppUpdateChecker
import com.meloder.app.engine.ActiveProcessRegistry
import com.meloder.app.engine.EngineManager
import com.meloder.app.engine.FfmpegRunner
import com.meloder.app.engine.YtDlpRunner
import com.meloder.app.extraction.ExtractorRegistry
import com.meloder.app.extraction.RedirectResolver
import okhttp3.OkHttpClient

interface AppContainer {
    val okHttpClient: OkHttpClient
    val engineManager: EngineManager
    val ytDlpRunner: YtDlpRunner
    val ffmpegRunner: FfmpegRunner
    val activeProcessRegistry: ActiveProcessRegistry
    val redirectResolver: RedirectResolver
    val extractorRegistry: ExtractorRegistry
    val settingsRepository: SettingsRepository
    val cookieStore: CookieStore
    val mediaStoreWriter: MediaStoreWriter
    val downloadRepository: DownloadRepository
    val appUpdateChecker: AppUpdateChecker
}

interface AppContainerProvider {
    val container: AppContainer
}
