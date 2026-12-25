package com.meloder.app.engine

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap

class DefaultFfmpegRunner(
    context: Context,
    private val engineManager: EngineManager,
) : FfmpegRunner {

    private val appContext = context.applicationContext
    private val conversionMutex = Mutex()
    private val pendingOrActiveIds = ConcurrentHashMap.newKeySet<String>()
    private val activeProcesses = ConcurrentHashMap<String, Process>()
    private val canceledProcessIds = ConcurrentHashMap.newKeySet<String>()

    override suspend fun convertMp4ToGif(
        processId: String,
        inputMp4: File,
        outputGif: File,
        fps: Int,
        maxWidth: Int,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!inputMp4.isFile || inputMp4.length() == 0L) {
            return@withContext Result.failure(
                IllegalArgumentException("Input MP4 file is missing or empty"),
            )
        }

        pendingOrActiveIds.add(processId)
        try {
            // Serialize FFmpeg executions so multiple transcodes never spike RSS on low-RAM devices.
            conversionMutex.withLock {
                if (canceledProcessIds.remove(processId)) {
                    return@withLock Result.failure(
                        CancellationException("FFmpeg conversion canceled"),
                    )
                }

                val initResult = engineManager.ensureInitialized()
                if (initResult.isFailure) {
                    return@withLock Result.failure(
                        initResult.exceptionOrNull()
                            ?: IllegalStateException("Engine failed to initialize"),
                    )
                }

                val nativeDir = File(appContext.applicationInfo.nativeLibraryDir)
                val ffmpegBinary = File(nativeDir, "libffmpeg.so")
                if (!ffmpegBinary.exists()) {
                    return@withLock Result.failure(
                        IllegalStateException(
                            "Bundled FFmpeg binary not found in native library directory",
                        ),
                    )
                }

                outputGif.parentFile?.mkdirs()
                if (outputGif.exists()) outputGif.delete()

                val lowRam = DeviceMemoryProfile.isLowRam(appContext)
                val safeFps = fps.coerceIn(5, 60)
                val safeWidth = DeviceMemoryProfile.gifMaxWidth(maxWidth, lowRam)
                val filterGraph =
                    "fps=$safeFps,scale=$safeWidth:-1:flags=lanczos,split[s0][s1];" +
                        "[s0]palettegen[p];[s1][p]paletteuse"

                val command = listOf(
                    ffmpegBinary.absolutePath,
                    "-y",
                    "-threads",
                    "2",
                    "-i",
                    inputMp4.absolutePath,
                    "-vf",
                    filterGraph,
                    "-loop",
                    "0",
                    outputGif.absolutePath,
                )

                val ffmpegLibDir = File(
                    appContext.noBackupFilesDir,
                    "youtubedl-android/packages/ffmpeg/usr/lib",
                ).absolutePath
                val pythonLibDir = File(
                    appContext.noBackupFilesDir,
                    "youtubedl-android/packages/python/usr/lib",
                ).absolutePath
                val ldLibraryPath = "$ffmpegLibDir:$pythonLibDir:${nativeDir.absolutePath}"

                val outputTail = ArrayDeque<String>()
                var process: Process? = null
                try {
                    val pb = ProcessBuilder(command).redirectErrorStream(true)
                    pb.environment()["LD_LIBRARY_PATH"] = ldLibraryPath
                    pb.environment()["TMPDIR"] = appContext.cacheDir.absolutePath

                    process = pb.start()
                    activeProcesses[processId] = process

                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line = reader.readLine()
                        while (line != null) {
                            if (outputTail.size >= MAX_LOG_LINES) outputTail.removeFirst()
                            outputTail.addLast(line.take(MAX_LINE_LENGTH))
                            line = reader.readLine()
                        }
                    }

                    val exitCode = process.waitFor()
                    val wasCanceled = canceledProcessIds.remove(processId) ||
                        !activeProcesses.containsKey(processId)
                    if (wasCanceled) {
                        outputGif.delete()
                        return@withLock Result.failure(
                            CancellationException("FFmpeg conversion canceled"),
                        )
                    }

                    if (exitCode != 0 || !outputGif.isFile || outputGif.length() == 0L) {
                        outputGif.delete()
                        val tail = outputTail.joinToString("\n").takeLast(MAX_ERROR_CHARS)
                        return@withLock Result.failure(
                            IllegalStateException("FFmpeg exited with code $exitCode: $tail"),
                        )
                    }

                    Result.success(outputGif)
                } catch (e: InterruptedException) {
                    process?.destroyForcibly()
                    outputGif.delete()
                    Thread.currentThread().interrupt()
                    Result.failure(CancellationException("FFmpeg conversion interrupted", e))
                } catch (e: Exception) {
                    outputGif.delete()
                    Result.failure(e)
                } finally {
                    activeProcesses.remove(processId)
                }
            }
        } finally {
            pendingOrActiveIds.remove(processId)
            canceledProcessIds.remove(processId)
        }
    }

    override fun cancel(processId: String): Boolean {
        if (!pendingOrActiveIds.contains(processId)) return false
        canceledProcessIds.add(processId)
        val process = activeProcesses.remove(processId)
        if (process != null) {
            runCatching { process.destroyForcibly() }
        }
        return true
    }

    private companion object {
        const val MAX_LOG_LINES = 40
        const val MAX_LINE_LENGTH = 240
        const val MAX_ERROR_CHARS = 500
    }
}
