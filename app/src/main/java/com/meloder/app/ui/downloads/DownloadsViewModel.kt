package com.meloder.app.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.meloder.app.data.repository.DownloadRepository
import com.meloder.app.domain.model.DownloadBatch
import com.meloder.app.domain.model.DownloadFilter
import com.meloder.app.domain.model.DownloadStatus
import com.meloder.app.domain.model.DownloadTask
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DownloadListEntry {
    val key: String
    val sortTimestamp: Long

    data class Single(val task: DownloadTask) : DownloadListEntry {
        override val key: String get() = "task_${task.id}"
        override val sortTimestamp: Long get() = task.createdAtMillis
    }

    data class BatchGroup(
        val batch: DownloadBatch,
        val tasks: List<DownloadTask>,
    ) : DownloadListEntry {
        override val key: String get() = "batch_${batch.batchId}"
        override val sortTimestamp: Long
            get() = maxOf(
                batch.createdAtMillis,
                tasks.maxOfOrNull { it.createdAtMillis } ?: 0L,
            )
    }
}

data class DownloadsUiState(
    val selectedFilter: DownloadFilter = DownloadFilter.ALL,
    val entries: List<DownloadListEntry> = emptyList(),
    val hasFailedTasks: Boolean = false,
    val hasCompletedTasks: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModel(
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(DownloadFilter.ALL)

    val uiState: StateFlow<DownloadsUiState> = selectedFilter
        .flatMapLatest { filter ->
            combine(
                downloadRepository.observeTasks(filter),
                downloadRepository.observeBatches(),
            ) { tasks, batches ->
                DownloadsUiState(
                    selectedFilter = filter,
                    entries = groupDownloadEntries(tasks, batches),
                    hasFailedTasks = tasks.any {
                        it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED
                    },
                    hasCompletedTasks = tasks.any { it.status == DownloadStatus.COMPLETED },
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = DownloadsUiState(),
        )

    fun selectFilter(filter: DownloadFilter) {
        selectedFilter.value = filter
    }

    fun pause(downloadId: String) {
        viewModelScope.launch {
            downloadRepository.pause(downloadId)
        }
    }

    fun cancel(downloadId: String) {
        viewModelScope.launch {
            downloadRepository.cancel(downloadId)
        }
    }

    fun retry(downloadId: String) {
        viewModelScope.launch {
            downloadRepository.retry(downloadId)
        }
    }

    fun retryAllFailed() {
        viewModelScope.launch {
            downloadRepository.retryAllFailed()
        }
    }

    fun deleteFromHistory(downloadId: String, deleteMediaFile: Boolean = false) {
        viewModelScope.launch {
            downloadRepository.deleteFromHistory(downloadId, deleteMediaFile)
        }
    }

    fun clearCompletedHistory() {
        viewModelScope.launch {
            downloadRepository.clearCompletedHistory()
        }
    }

    companion object {
        internal fun groupDownloadEntries(
            tasks: List<DownloadTask>,
            batches: List<DownloadBatch>,
        ): List<DownloadListEntry> {
            val batchById = batches.associateBy { it.batchId }
            val result = mutableListOf<DownloadListEntry>()
            val batched = linkedMapOf<String, MutableList<DownloadTask>>()

            tasks.forEach { task ->
                val batchId = task.batchId
                if (batchId == null) {
                    result += DownloadListEntry.Single(task)
                } else {
                    batched.getOrPut(batchId) { mutableListOf() }.add(task)
                }
            }

            batched.forEach { (batchId, groupTasks) ->
                val orderedTasks = groupTasks.sortedBy { it.itemIndex }
                val first = orderedTasks.first()
                val batch = batchById[batchId] ?: DownloadBatch(
                    batchId = batchId,
                    sourceUrl = first.sourceUrl,
                    platform = first.platform,
                    title = first.title,
                    author = first.author,
                    thumbnailUrl = first.thumbnailUrl,
                    totalItems = orderedTasks.size,
                    createdAtMillis = first.createdAtMillis,
                )
                result += DownloadListEntry.BatchGroup(batch = batch, tasks = orderedTasks)
            }

            return result.sortedByDescending { it.sortTimestamp }
        }

        fun factory(downloadRepository: DownloadRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DownloadsViewModel(downloadRepository) as T
            }
    }
}
