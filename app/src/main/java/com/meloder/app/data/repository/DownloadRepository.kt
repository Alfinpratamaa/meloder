package com.meloder.app.data.repository

import com.meloder.app.domain.model.DownloadBatch
import com.meloder.app.domain.model.DownloadFilter
import com.meloder.app.domain.model.DownloadTask
import com.meloder.app.domain.model.EnqueueItemRequest
import com.meloder.app.domain.model.MediaPreview
import kotlinx.coroutines.flow.Flow

interface DownloadRepository {
    fun observeTasks(filter: DownloadFilter = DownloadFilter.ALL): Flow<List<DownloadTask>>
    fun observeBatches(): Flow<List<DownloadBatch>>
    fun observeActiveCount(): Flow<Int>

    suspend fun enqueuePreview(
        preview: MediaPreview,
        selectedItems: List<EnqueueItemRequest>,
    ): List<String>

    suspend fun enqueueBatchPreviews(
        entries: List<Pair<MediaPreview, List<EnqueueItemRequest>>>,
    ): List<String>

    suspend fun pause(downloadId: String)
    suspend fun cancel(downloadId: String)
    suspend fun retry(downloadId: String)
    suspend fun retryAllFailed()
    suspend fun deleteFromHistory(downloadId: String, deleteMediaFile: Boolean = false)
    suspend fun clearCompletedHistory()
    suspend fun reconcileOrphanedTasks()
}
