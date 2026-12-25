package com.meloder.app.di

import android.content.Context
import com.meloder.app.BuildConfig
import com.meloder.app.data.local.cookies.CookieStore
import com.meloder.app.data.local.cookies.LocalCookieStore
import com.meloder.app.data.local.db.MeloderDatabase
import com.meloder.app.data.local.prefs.DataStoreSettingsRepository
import com.meloder.app.data.local.prefs.SettingsRepository
import com.meloder.app.data.repository.DefaultDownloadRepository
import com.meloder.app.data.repository.DownloadRepository
import com.meloder.app.data.storage.AndroidMediaStoreWriter
import com.meloder.app.data.storage.MediaStoreWriter
import com.meloder.app.data.update.AppUpdateChecker
import com.meloder.app.data.update.GitHubAppUpdateChecker
import com.meloder.app.engine.ActiveProcessRegistry
import com.meloder.app.engine.DefaultEngineManager
import com.meloder.app.engine.DefaultFfmpegRunner
import com.meloder.app.engine.DefaultYtDlpRunner
import com.meloder.app.engine.EngineManager
import com.meloder.app.engine.FfmpegRunner
import com.meloder.app.engine.YtDlpRunner
import com.meloder.app.extraction.ExtractorRegistry
import com.meloder.app.extraction.OkHttpRedirectResolver
import com.meloder.app.extraction.RedirectResolver
import com.meloder.app.extraction.instagram.InstagramExtractor
import com.meloder.app.extraction.threads.ThreadsExtractor
import com.meloder.app.extraction.tiktok.TikTokExtractor
import com.meloder.app.extraction.x.XExtractor
import com.meloder.app.extraction.youtube.YouTubeExtractor
import com.meloder.app.worker.DownloadWorkScheduler
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class DefaultAppContainer(
    context: Context,
) : AppContainer {

    private val appContext = context.applicationContext

    override val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    override val engineManager: EngineManager by lazy {
        DefaultEngineManager(appContext)
    }

    override val ytDlpRunner: YtDlpRunner by lazy {
        DefaultYtDlpRunner(engineManager)
    }

    override val ffmpegRunner: FfmpegRunner by lazy {
        DefaultFfmpegRunner(appContext, engineManager)
    }

    override val activeProcessRegistry: ActiveProcessRegistry by lazy {
        ActiveProcessRegistry()
    }

    override val redirectResolver: RedirectResolver by lazy {
        OkHttpRedirectResolver(okHttpClient)
    }

    override val extractorRegistry: ExtractorRegistry by lazy {
        ExtractorRegistry(
            extractors = listOf(
                YouTubeExtractor(ytDlpRunner),
                TikTokExtractor(ytDlpRunner, okHttpClient),
                InstagramExtractor(ytDlpRunner, okHttpClient),
                XExtractor(ytDlpRunner, okHttpClient),
                ThreadsExtractor(okHttpClient),
            ),
            redirectResolver = redirectResolver,
        )
    }

    override val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(appContext)
    }

    override val cookieStore: CookieStore by lazy {
        LocalCookieStore(appContext)
    }

    override val mediaStoreWriter: MediaStoreWriter by lazy {
        AndroidMediaStoreWriter(appContext)
    }

    private val database: MeloderDatabase by lazy {
        MeloderDatabase.create(appContext)
    }

    private val workScheduler: DownloadWorkScheduler by lazy {
        DownloadWorkScheduler(appContext)
    }

    override val downloadRepository: DownloadRepository by lazy {
        DefaultDownloadRepository(
            database = database,
            workScheduler = workScheduler,
            activeProcessRegistry = activeProcessRegistry,
            mediaStoreWriter = mediaStoreWriter,
            settingsRepository = settingsRepository,
        )
    }

    override val appUpdateChecker: AppUpdateChecker by lazy {
        GitHubAppUpdateChecker(
            okHttpClient = okHttpClient,
            currentVersion = BuildConfig.VERSION_NAME,
            repoSlug = BuildConfig.GITHUB_REPO,
        )
    }
}
