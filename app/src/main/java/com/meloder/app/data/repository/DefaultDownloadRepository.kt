package com.meloder.app.data.repository

import com.meloder.app.data.local.db.BatchGroupEntity
import com.meloder.app.data.local.db.DownloadEntity
import com.meloder.app.data.local.db.MeloderDatabase
import com.meloder.app.data.local.db.encodeHeadersToJson
import com.meloder.app.data.local.db.toDomain
import com.meloder.app.data.local.prefs.SettingsRepository
import com.meloder.app.data.storage.MediaStoreWriter
import com.meloder.app.domain.model.DownloadBatch
import com.meloder.app.domain.model.DownloadFilter
import com.meloder.app.domain.model.DownloadStatus
import com.meloder.app.domain.model.DownloadTask
import com.meloder.app.domain.model.EnqueueItemRequest
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.MediaPreview
import com.meloder.app.engine.ActiveProcessRegistry
import com.meloder.app.worker.DownloadWorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class DefaultDownloadRepository(
    database: MeloderDatabase,
    private val workScheduler: DownloadWorkScheduler,
    private val activeProcessRegistry: ActiveProcessRegistry,
    private val mediaStoreWriter: MediaStoreWriter,
    private val settingsRepository: SettingsRepository,
) : DownloadRepository {

    private val dao = database.downloadDao()

    override fun observeTasks(filter: DownloadFilter): Flow<List<DownloadTask>> {
        val source = when (filter) {
            DownloadFilter.ALL -> dao.observeAllTasks()
            DownloadFilter.ACTIVE -> dao.observeTasksByStatuses(
                listOf(
                    DownloadStatus.QUEUED.name,
                    DownloadStatus.RUNNING.name,
                    DownloadStatus.PAUSED.name,
                ),
            )
            DownloadFilter.COMPLETED -> dao.observeTasksByStatuses(
                listOf(DownloadStatus.COMPLETED.name),
            )
            DownloadFilter.FAILED -> dao.observeTasksByStatuses(
                listOf(
                    DownloadStatus.FAILED.name,
                    DownloadStatus.CANCELED.name,
                ),
            )
        }
        return source.map { rows -> rows.map(DownloadEntity::toDomain) }
    }

    override fun observeBatches(): Flow<List<DownloadBatch>> =
        dao.observeBatchGroups().map { rows -> rows.map(BatchGroupEntity::toDomain) }

    override fun observeActiveCount(): Flow<Int> =
        dao.observeActiveCount(
            listOf(DownloadStatus.QUEUED.name, DownloadStatus.RUNNING.name),
        )

    override suspend fun enqueuePreview(
        preview: MediaPreview,
        selectedItems: List<EnqueueItemRequest>,
    ): List<String> = enqueueBatchPreviews(listOf(preview to selectedItems))

    override suspend fun enqueueBatchPreviews(
        entries: List<Pair<MediaPreview, List<EnqueueItemRequest>>>,
    ): List<String> = withContext(Dispatchers.IO) {
        val enqueuedIds = mutableListOf<String>()
        val baseTime = System.currentTimeMillis()
        var seq = 0L

        for ((preview, selectedItems) in entries) {
            if (selectedItems.isEmpty()) continue
            val batchId = if (selectedItems.size > 1) UUID.randomUUID().toString() else null
            val batchEntity = batchId?.let { id ->
                BatchGroupEntity(
                    batchId = id,
                    sourceUrl = preview.canonicalUrl,
                    platform = preview.platform.name,
                    title = preview.title,
                    author = preview.author ?: preview.authorHandle,
                    thumbnailUrl = preview.thumbnailUrl,
                    totalItems = selectedItems.size,
                    createdAtMillis = baseTime + seq,
                )
            }

            val entities = selectedItems.map { req ->
                val taskId = UUID.randomUUID().toString()
                enqueuedIds += taskId
                val item = req.item
                val timestamp = baseTime + seq
                seq += 1L

                DownloadEntity(
                    id = taskId,
                    batchId = batchId,
                    itemIndex = item.index,
                    platform = preview.platform.name,
                    sourceUrl = preview.canonicalUrl,
                    directMediaUrl = item.directMediaUrl,
                    requestHeadersJson = item.requestHeaders.encodeHeadersToJson(),
                    extractionEngine = item.extractionEngine.name,
                    ytDlpPlaylistIndex = item.ytDlpPlaylistIndex,
                    title = item.title.ifBlank { preview.title },
                    author = preview.author ?: preview.authorHandle,
                    thumbnailUrl = item.thumbnailUrl ?: preview.thumbnailUrl,
                    mediaType = item.mediaType.name,
                    preset = req.preset.name,
                    status = DownloadStatus.QUEUED.name,
                    progressPercent = -1,
                    downloadedBytes = 0L,
                    totalBytes = null,
                    speedBytesPerSec = null,
                    etaSeconds = null,
                    mediaStoreUri = null,
                    relativePath = null,
                    fileName = null,
                    mimeType = item.mimeTypeHint,
                    errorCode = null,
                    errorMessage = null,
                    createdAtMillis = timestamp,
                    completedAtMillis = null,
                )
            }

            dao.insertBatchAndTasks(batchEntity, entities)
        }

        if (enqueuedIds.isNotEmpty()) {
            val maxConcurrency = settingsRepository.getCurrentSettings().maxConcurrentDownloads
            workScheduler.ensureSlotsRunning(maxConcurrency)
        }

        enqueuedIds
    }

    override suspend fun pause(downloadId: String): Unit = withContext(Dispatchers.IO) {
        dao.updateStatusIfNotCompleted(downloadId, DownloadStatus.PAUSED.name)
        activeProcessRegistry.cancel(downloadId)
    }

    override suspend fun cancel(downloadId: String): Unit = withContext(Dispatchers.IO) {
        dao.updateStatusIfNotCompleted(downloadId, DownloadStatus.CANCELED.name)
        activeProcessRegistry.cancel(downloadId)
    }

    override suspend fun retry(downloadId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getById(downloadId) ?: return@withContext
        if (existing.status == DownloadStatus.COMPLETED.name) return@withContext
        dao.resetForRetry(downloadId)
        val maxConcurrency = settingsRepository.getCurrentSettings().maxConcurrentDownloads
        workScheduler.ensureSlotsRunning(maxConcurrency)
    }

    override suspend fun retryAllFailed() = withContext(Dispatchers.IO) {
        val updated = dao.retryAllFailed()
        if (updated > 0) {
            val maxConcurrency = settingsRepository.getCurrentSettings().maxConcurrentDownloads
            workScheduler.ensureSlotsRunning(maxConcurrency)
        }
    }

    override suspend fun deleteFromHistory(
        downloadId: String,
        deleteMediaFile: Boolean,
    ) = withContext(Dispatchers.IO) {
        val existing = dao.getById(downloadId) ?: return@withContext
        activeProcessRegistry.cancel(downloadId)
        if (deleteMediaFile && !existing.mediaStoreUri.isNullOrBlank()) {
            mediaStoreWriter.deleteMediaUri(existing.mediaStoreUri)
        }
        dao.deleteById(downloadId)
        dao.deleteOrphanBatches()
    }

    override suspend fun clearCompletedHistory() = withContext(Dispatchers.IO) {
        dao.deleteCompleted()
        dao.deleteOrphanBatches()
    }

    override suspend fun reconcileOrphanedTasks() = withContext(Dispatchers.IO) {
        val requeued = dao.requeueOrphanedRunning()
        workScheduler.pruneStaleStagingDirs()
        val queuedCount = dao.countQueued()
        if (requeued > 0 || queuedCount > 0) {
            val maxConcurrency = settingsRepository.getCurrentSettings().maxConcurrentDownloads
            workScheduler.ensureSlotsRunning(maxConcurrency)
        }
    }

    // Internal worker coordination helpers (keeps public DownloadRepository contract slim)

    internal suspend fun claimNextQueuedTask(): DownloadTask? =
        dao.claimNextQueuedTask()?.toDomain()

    internal suspend fun getTaskStatus(downloadId: String): DownloadStatus? =
        dao.getById(downloadId)?.status?.let { name ->
            DownloadStatus.entries.firstOrNull { it.name == name }
        }

    internal suspend fun updateProgress(
        downloadId: String,
        progressPercent: Int,
        downloadedBytes: Long = 0L,
        totalBytes: Long? = null,
        speedBytesPerSec: Long? = null,
        etaSeconds: Long? = null,
    ) {
        dao.updateProgress(
            id = downloadId,
            progressPercent = progressPercent,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBytesPerSec,
            etaSeconds = etaSeconds,
        )
    }

    internal suspend fun updateDirectMediaSource(
        downloadId: String,
        directMediaUrl: String,
        headers: Map<String, String>,
    ) {
        dao.updateDirectMediaSource(
            id = downloadId,
            directMediaUrl = directMediaUrl,
            headersJson = headers.encodeHeadersToJson(),
        )
    }

    internal suspend fun markCompleted(
        downloadId: String,
        mediaStoreUri: String,
        relativePath: String,
        fileName: String,
        mimeType: String,
    ) {
        dao.markCompleted(
            id = downloadId,
            mediaStoreUri = mediaStoreUri,
            relativePath = relativePath,
            fileName = fileName,
            mimeType = mimeType,
            completedAtMillis = System.currentTimeMillis(),
        )
    }

    internal suspend fun markFailedIfRunning(
        downloadId: String,
        errorCode: ExtractionErrorCode?,
        errorMessage: String,
    ) {
        dao.markFailedIfRunning(
            id = downloadId,
            errorCode = errorCode?.name,
            errorMessage = errorMessage,
        )
    }
}
