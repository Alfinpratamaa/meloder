package com.meloder.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.meloder.app.domain.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAtMillis DESC, itemIndex ASC")
    fun observeAllTasks(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN (:statuses) ORDER BY createdAtMillis DESC, itemIndex ASC")
    fun observeTasksByStatuses(statuses: List<String>): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM batch_groups ORDER BY createdAtMillis DESC")
    fun observeBatchGroups(): Flow<List<BatchGroupEntity>>

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN (:activeStatuses)")
    fun observeActiveCount(activeStatuses: List<String>): Flow<Int>

    @Query("SELECT COUNT(*) FROM downloads WHERE status = :queuedStatus")
    suspend fun countQueued(queuedStatus: String = DownloadStatus.QUEUED.name): Int

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatch(batch: BatchGroupEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<DownloadEntity>)

    @Transaction
    suspend fun insertBatchAndTasks(
        batch: BatchGroupEntity?,
        tasks: List<DownloadEntity>,
    ) {
        if (batch != null) insertBatch(batch)
        insertTasks(tasks)
    }

    @Query(
        "SELECT * FROM downloads WHERE status = :queuedStatus " +
            "ORDER BY createdAtMillis ASC, itemIndex ASC LIMIT 1",
    )
    suspend fun findNextQueued(queuedStatus: String = DownloadStatus.QUEUED.name): DownloadEntity?

    @Query(
        "UPDATE downloads SET status = :runningStatus, errorCode = NULL, errorMessage = NULL, " +
            "progressPercent = -1, speedBytesPerSec = NULL, etaSeconds = NULL " +
            "WHERE id = :id AND status = :queuedStatus",
    )
    suspend fun markRunningIfQueued(
        id: String,
        queuedStatus: String = DownloadStatus.QUEUED.name,
        runningStatus: String = DownloadStatus.RUNNING.name,
    ): Int

    @Transaction
    suspend fun claimNextQueuedTask(): DownloadEntity? {
        repeat(3) {
            val candidate = findNextQueued() ?: return null
            if (markRunningIfQueued(candidate.id) == 1) {
                return candidate.copy(
                    status = DownloadStatus.RUNNING.name,
                    errorCode = null,
                    errorMessage = null,
                    progressPercent = -1,
                )
            }
        }
        return null
    }

    @Query(
        "UPDATE downloads SET progressPercent = :progressPercent, downloadedBytes = :downloadedBytes, " +
            "totalBytes = :totalBytes, speedBytesPerSec = :speedBytesPerSec, etaSeconds = :etaSeconds " +
            "WHERE id = :id AND status = :runningStatus",
    )
    suspend fun updateProgress(
        id: String,
        progressPercent: Int,
        downloadedBytes: Long,
        totalBytes: Long?,
        speedBytesPerSec: Long?,
        etaSeconds: Long?,
        runningStatus: String = DownloadStatus.RUNNING.name,
    )

    @Query(
        "UPDATE downloads SET directMediaUrl = :directMediaUrl, requestHeadersJson = :headersJson " +
            "WHERE id = :id",
    )
    suspend fun updateDirectMediaSource(
        id: String,
        directMediaUrl: String,
        headersJson: String,
    )

    @Query(
        "UPDATE downloads SET status = :completedStatus, progressPercent = 100, " +
            "mediaStoreUri = :mediaStoreUri, relativePath = :relativePath, fileName = :fileName, " +
            "mimeType = :mimeType, speedBytesPerSec = NULL, etaSeconds = NULL, " +
            "errorCode = NULL, errorMessage = NULL, completedAtMillis = :completedAtMillis " +
            "WHERE id = :id",
    )
    suspend fun markCompleted(
        id: String,
        mediaStoreUri: String,
        relativePath: String,
        fileName: String,
        mimeType: String,
        completedAtMillis: Long,
        completedStatus: String = DownloadStatus.COMPLETED.name,
    )

    @Query(
        "UPDATE downloads SET status = :failedStatus, errorCode = :errorCode, " +
            "errorMessage = :errorMessage, speedBytesPerSec = NULL, etaSeconds = NULL " +
            "WHERE id = :id AND status = :runningStatus",
    )
    suspend fun markFailedIfRunning(
        id: String,
        errorCode: String?,
        errorMessage: String,
        failedStatus: String = DownloadStatus.FAILED.name,
        runningStatus: String = DownloadStatus.RUNNING.name,
    )

    @Query(
        "UPDATE downloads SET status = :status, speedBytesPerSec = NULL, etaSeconds = NULL " +
            "WHERE id = :id AND status != :completedStatus",
    )
    suspend fun updateStatusIfNotCompleted(
        id: String,
        status: String,
        completedStatus: String = DownloadStatus.COMPLETED.name,
    )

    @Query(
        "UPDATE downloads SET status = :queuedStatus, progressPercent = -1, downloadedBytes = 0, " +
            "speedBytesPerSec = NULL, etaSeconds = NULL, errorCode = NULL, errorMessage = NULL " +
            "WHERE id = :id",
    )
    suspend fun resetForRetry(
        id: String,
        queuedStatus: String = DownloadStatus.QUEUED.name,
    )

    @Query(
        "UPDATE downloads SET status = :queuedStatus, progressPercent = -1, downloadedBytes = 0, " +
            "speedBytesPerSec = NULL, etaSeconds = NULL, errorCode = NULL, errorMessage = NULL " +
            "WHERE status = :failedStatus",
    )
    suspend fun retryAllFailed(
        failedStatus: String = DownloadStatus.FAILED.name,
        queuedStatus: String = DownloadStatus.QUEUED.name,
    ): Int

    @Query(
        "UPDATE downloads SET status = :queuedStatus, progressPercent = -1, " +
            "speedBytesPerSec = NULL, etaSeconds = NULL WHERE status = :runningStatus",
    )
    suspend fun requeueOrphanedRunning(
        runningStatus: String = DownloadStatus.RUNNING.name,
        queuedStatus: String = DownloadStatus.QUEUED.name,
    ): Int

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads WHERE status = :completedStatus")
    suspend fun deleteCompleted(completedStatus: String = DownloadStatus.COMPLETED.name)

    @Query(
        "DELETE FROM batch_groups WHERE batchId NOT IN " +
            "(SELECT DISTINCT batchId FROM downloads WHERE batchId IS NOT NULL)",
    )
    suspend fun deleteOrphanBatches()
}
