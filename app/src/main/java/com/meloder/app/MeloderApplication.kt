package com.meloder.app

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import com.meloder.app.di.AppContainer
import com.meloder.app.di.AppContainerProvider
import com.meloder.app.di.DefaultAppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class MeloderApplication : Application(), AppContainerProvider, SingletonImageLoader.Factory {

    override val container: AppContainer by lazy {
        DefaultAppContainer(this)
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var imageLoaderInitialized = false

    override fun onCreate() {
        super.onCreate()
        // Keep cold start lightweight: never initialize YoutubeDL or FFmpeg here.
        appScope.launch {
            runCatching {
                container.downloadRepository.reconcileOrphanedTasks()
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        imageLoaderInitialized = true
        val lowRam = isLowRamDevice()
        return ImageLoader.Builder(context)
            .allowRgb565(lowRam)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, if (lowRam) 0.12 else 0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, IMAGE_CACHE_DIR))
                    .maxSizeBytes(IMAGE_DISK_CACHE_BYTES)
                    .build()
            }
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { container.okHttpClient },
                    ),
                )
            }
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (imageLoaderInitialized && level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            SingletonImageLoader.get(this).memoryCache?.clear()
        }
    }

    private fun isLowRamDevice(): Boolean {
        val am = getSystemService(ACTIVITY_SERVICE) as? ActivityManager ?: return false
        if (am.isLowRamDevice) return true
        val memoryInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memoryInfo)
        return memoryInfo.totalMem in 1L..LOW_RAM_THRESHOLD_BYTES
    }

    private companion object {
        const val IMAGE_CACHE_DIR = "image_cache"
        const val IMAGE_DISK_CACHE_BYTES = 50L * 1024L * 1024L
        const val LOW_RAM_THRESHOLD_BYTES = 3L * 1024L * 1024L * 1024L
    }
}
