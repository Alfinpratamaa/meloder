package com.meloder.app.ui.downloads

import app.cash.turbine.test
import com.meloder.app.data.repository.DownloadRepository
import com.meloder.app.domain.model.DownloadBatch
import com.meloder.app.domain.model.DownloadFilter
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.DownloadStatus
import com.meloder.app.domain.model.DownloadTask
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var downloadRepository: DownloadRepository
    private lateinit var viewModel: DownloadsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        downloadRepository = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `groupDownloadEntries groups batch tasks and sorts newest first`() {
        val batch = DownloadBatch(
            batchId = "b1",
            sourceUrl = "https://www.instagram.com/p/123/",
            platform = Platform.INSTAGRAM,
            title = "Carousel",
            totalItems = 2,
            createdAtMillis = 2_000L,
        )
        val batchTask2 = task("t2", batchId = "b1", itemIndex = 1, createdAt = 2_100L)
        val batchTask1 = task("t1", batchId = "b1", itemIndex = 0, createdAt = 2_000L)
        val standaloneNew = task("t3", batchId = null, createdAt = 3_000L)
        val standaloneOld = task("t0", batchId = null, createdAt = 1_000L)

        val grouped = DownloadsViewModel.groupDownloadEntries(
            tasks = listOf(batchTask2, standaloneOld, standaloneNew, batchTask1),
            batches = listOf(batch),
        )

        assertEquals(3, grouped.size)
        assertEquals("task_t3", grouped[0].key)
        assertEquals("batch_b1", grouped[1].key)
        val batchEntry = grouped[1] as DownloadListEntry.BatchGroup
        assertEquals(listOf("t1", "t2"), batchEntry.tasks.map { it.id })
        assertEquals("task_t0", grouped[2].key)
    }

    @Test
    fun `selectFilter queries repository for selected filter`() = runTest(testDispatcher) {
        val allTask = task("t1", status = DownloadStatus.COMPLETED)
        val failedTask = task("t2", status = DownloadStatus.FAILED)

        every { downloadRepository.observeTasks(DownloadFilter.ALL) } returns flowOf(listOf(allTask))
        every { downloadRepository.observeTasks(DownloadFilter.FAILED) } returns flowOf(listOf(failedTask))
        every { downloadRepository.observeBatches() } returns flowOf(emptyList())

        viewModel = DownloadsViewModel(downloadRepository)

        viewModel.uiState.test {
            // Initial default state
            awaitItem()
            val allState = awaitItem()
            assertEquals(DownloadFilter.ALL, allState.selectedFilter)
            assertTrue(allState.hasCompletedTasks)

            viewModel.selectFilter(DownloadFilter.FAILED)
            val failedState = awaitItem()
            assertEquals(DownloadFilter.FAILED, failedState.selectedFilter)
            assertTrue(failedState.hasFailedTasks)
            assertEquals(listOf("task_t2"), failedState.entries.map { it.key })
        }
    }

    @Test
    fun `actions delegate cleanly to repository`() = runTest(testDispatcher) {
        every { downloadRepository.observeTasks(any()) } returns flowOf(emptyList())
        every { downloadRepository.observeBatches() } returns flowOf(emptyList())

        viewModel = DownloadsViewModel(downloadRepository)
        viewModel.pause("t1")
        viewModel.cancel("t1")
        viewModel.retry("t1")
        viewModel.retryAllFailed()
        viewModel.deleteFromHistory("t1", deleteMediaFile = true)
        viewModel.clearCompletedHistory()
        advanceUntilIdle()

        coVerify(exactly = 1) { downloadRepository.pause("t1") }
        coVerify(exactly = 1) { downloadRepository.cancel("t1") }
        coVerify(exactly = 1) { downloadRepository.retry("t1") }
        coVerify(exactly = 1) { downloadRepository.retryAllFailed() }
        coVerify(exactly = 1) { downloadRepository.deleteFromHistory("t1", true) }
        coVerify(exactly = 1) { downloadRepository.clearCompletedHistory() }
    }

    private fun task(
        id: String,
        batchId: String? = null,
        itemIndex: Int = 0,
        status: DownloadStatus = DownloadStatus.QUEUED,
        createdAt: Long = 1_000L,
    ) = DownloadTask(
        id = id,
        batchId = batchId,
        itemIndex = itemIndex,
        platform = Platform.YOUTUBE,
        sourceUrl = "https://youtu.be/$id",
        title = "Task $id",
        mediaType = MediaType.VIDEO,
        preset = DownloadPreset.VIDEO_1080P,
        status = status,
        createdAtMillis = createdAt,
    )
}
