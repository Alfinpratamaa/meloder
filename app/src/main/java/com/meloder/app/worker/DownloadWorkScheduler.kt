package com.meloder.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.meloder.app.engine.DeviceMemoryProfile
import java.io.File

class DownloadWorkScheduler(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)

    fun ensureSlotsRunning(maxConcurrency: Int) {
        val slotCount = DeviceMemoryProfile.effectiveMaxConcurrency(
            requested = maxConcurrency,
            isLowRam = DeviceMemoryProfile.isLowRam(appContext),
        )
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        for (slot in 0 until slotCount) {
            val request = OneTimeWorkRequestBuilder<DownloadSlotWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_SLOT_INDEX to slot))
                .build()

            workManager.enqueueUniqueWork(
                "$WORK_NAME_PREFIX$slot",
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }

    /**
     * Deletes stale staging directories left over after a crash or process kill.
     * Safe to invoke during cold-start reconciliation before workers claim tasks.
     */
    internal fun pruneStaleStagingDirs() {
        runCatching {
            val stagingRoot = File(appContext.cacheDir, STAGING_ROOT_NAME)
            if (stagingRoot.exists()) {
                stagingRoot.deleteRecursively()
            }
        }
    }

    companion object {
        const val KEY_SLOT_INDEX = "slot_index"
        const val STAGING_ROOT_NAME = "staging"
        private const val WORK_NAME_PREFIX = "meloder_slot_"
    }
}
