package com.meloder.app.engine

import android.content.Context
import com.meloder.app.domain.model.EngineUpdateChannel
import com.meloder.app.domain.model.EngineUpdateResult
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DefaultEngineManager(
    context: Context,
) : EngineManager {

    private val appContext = context.applicationContext
    private val initMutex = Mutex()

    @Volatile
    private var initialized = false

    override suspend fun ensureInitialized(): Result<Unit> = withContext(Dispatchers.IO) {
        if (initialized) return@withContext Result.success(Unit)
        initMutex.withLock {
            if (initialized) return@withContext Result.success(Unit)
            runCatching {
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                initialized = true
            }
        }
    }

    override suspend fun getEngineVersion(): String? = withContext(Dispatchers.IO) {
        runCatching {
            YoutubeDL.getInstance().version(appContext)
        }.getOrNull()
    }

    override suspend fun updateEngine(channel: EngineUpdateChannel): EngineUpdateResult =
        withContext(Dispatchers.IO) {
            val initResult = ensureInitialized()
            if (initResult.isFailure) {
                return@withContext EngineUpdateResult.Failed(
                    message = initResult.exceptionOrNull()?.message
                        ?: "Failed to initialize extraction engine.",
                )
            }

            val ytChannel = when (channel) {
                EngineUpdateChannel.STABLE -> YoutubeDL.UpdateChannel.STABLE
                EngineUpdateChannel.NIGHTLY -> YoutubeDL.UpdateChannel.NIGHTLY
            }

            try {
                val status: YoutubeDL.UpdateStatus? =
                    YoutubeDL.getInstance().updateYoutubeDL(appContext, ytChannel)
                val version = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull()
                when (status) {
                    YoutubeDL.UpdateStatus.DONE -> EngineUpdateResult.Updated(version)
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE,
                    null -> EngineUpdateResult.AlreadyUpToDate(version)
                }
            } catch (e: YoutubeDLException) {
                mapUpdateError(e)
            } catch (e: Exception) {
                mapUpdateError(e)
            }
        }

    private fun mapUpdateError(error: Throwable): EngineUpdateResult {
        val combined = generateSequence(error) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
            .lowercase()

        return if (
            combined.contains("403") ||
            combined.contains("429") ||
            combined.contains("rate limit")
        ) {
            EngineUpdateResult.RateLimited(
                message = "GitHub API rate limit reached on this network. " +
                    "Wait a while or switch networks and try again. Bundled engine remains usable.",
            )
        } else {
            EngineUpdateResult.Failed(
                message = error.message?.takeIf { it.isNotBlank() }
                    ?: "Could not update extraction engine. Bundled engine remains usable.",
            )
        }
    }
}
