package com.meloder.app.ui.home

import app.cash.turbine.test
import com.meloder.app.data.local.cookies.CookieStore
import com.meloder.app.data.local.prefs.SettingsRepository
import com.meloder.app.data.repository.DownloadRepository
import com.meloder.app.domain.model.AppSettings
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionError
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaItem
import com.meloder.app.domain.model.MediaPreview
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import com.meloder.app.extraction.ExtractorRegistry
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class HomeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var extractorRegistry: ExtractorRegistry
    private lateinit var downloadRepository: DownloadRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var cookieStore: CookieStore
    private lateinit var viewModel: HomeViewModel

    private val defaultSettings = AppSettings(
        defaultVideoPreset = DownloadPreset.VIDEO_720P,
        defaultAudioPreset = DownloadPreset.AUDIO_MP3,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        extractorRegistry = mockk()
        downloadRepository = mockk(relaxed = true)
        settingsRepository = mockk()
        cookieStore = mockk()

        coEvery { settingsRepository.getCurrentSettings() } returns defaultSettings
        coEvery { cookieStore.resolveCookieFileFor(any(), any()) } returns null

        viewModel = HomeViewModel(
            extractorRegistry = extractorRegistry,
            downloadRepository = downloadRepository,
            settingsRepository = settingsRepository,
            cookieStore = cookieStore,
            ioDispatcher = testDispatcher,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `resolveDraft applies default preset from settings and selects all items`() = runTest(testDispatcher) {
        val url = "https://youtu.be/abc123"
        val preview = sampleVideoPreview(url)
        every { extractorRegistry.extractUrls(url) } returns listOf(url)
        coEvery { extractorRegistry.resolve(url, any()) } returns ExtractionResult.Success(preview)

        val draftId = viewModel.uiState.value.drafts.first().id
        viewModel.onDraftTextChanged(draftId, url)
        viewModel.resolveDraft(draftId)
        advanceUntilIdle()

        val resolved = viewModel.uiState.value.drafts.first().resolvedPreviews.single()
        assertEquals(DownloadPreset.VIDEO_720P, resolved.selectedPreset)
        assertEquals(setOf("v1"), resolved.selectedItemIds)
    }

    @Test
    fun `resolveDraft with invalid input surfaces unsupported error`() = runTest(testDispatcher) {
        every { extractorRegistry.extractUrls("not a link") } returns emptyList()

        val draftId = viewModel.uiState.value.drafts.first().id
        viewModel.onDraftTextChanged(draftId, "not a link")
        viewModel.resolveDraft(draftId)

        val errors = viewModel.uiState.value.drafts.first().errors
        assertEquals(1, errors.size)
        assertEquals(ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA, errors.first().error.code)
    }

    @Test
    fun `onIncomingSharedText auto resolves and keeps login error guidance`() = runTest(testDispatcher) {
        val url = "https://www.instagram.com/stories/user/123"
        every { extractorRegistry.extractUrls(url) } returns listOf(url)
        coEvery { extractorRegistry.resolve(url, any()) } returns ExtractionResult.Failure(
            ExtractionError(
                code = ExtractionErrorCode.LOGIN_REQUIRED,
                message = "Import Instagram cookies to view stories.",
            ),
        )

        viewModel.onIncomingSharedText(url)
        advanceUntilIdle()

        val error = viewModel.uiState.value.drafts.first().errors.single().error
        assertEquals(ExtractionErrorCode.LOGIN_REQUIRED, error.code)
        assertTrue(error.suggestCookies)
    }

    @Test
    fun `enqueuePreview emits permission and enqueued events and clears resolved preview`() = runTest(testDispatcher) {
        val url = "https://youtu.be/abc123"
        val preview = sampleVideoPreview(url)
        every { extractorRegistry.extractUrls(url) } returns listOf(url)
        coEvery { extractorRegistry.resolve(url, any()) } returns ExtractionResult.Success(preview)
        coEvery { downloadRepository.enqueuePreview(preview, any()) } returns listOf("task-1")

        val draftId = viewModel.uiState.value.drafts.first().id
        viewModel.onDraftTextChanged(draftId, url)
        viewModel.resolveDraft(draftId)
        advanceUntilIdle()

        val previewId = viewModel.uiState.value.drafts.first().resolvedPreviews.single().id

        viewModel.events.test {
            viewModel.enqueuePreview(draftId, previewId)
            advanceUntilIdle()

            assertEquals(HomeEvent.RequestNotificationPermission, awaitItem())
            assertEquals(HomeEvent.Enqueued(1), awaitItem())
        }

        assertTrue(viewModel.uiState.value.drafts.first().resolvedPreviews.isEmpty())
        assertEquals("", viewModel.uiState.value.drafts.first().rawInput)
        coVerify(exactly = 1) { downloadRepository.enqueuePreview(preview, any()) }
    }

    @Test
    fun `mixed carousel falls back to image original preset for photo items`() {
        val videoItem = MediaItem(
            id = "m1",
            index = 0,
            mediaType = MediaType.VIDEO,
            title = "Clip",
        )
        val photoItem = MediaItem(
            id = "m2",
            index = 1,
            mediaType = MediaType.IMAGE,
            title = "Photo",
        )
        val preview = MediaPreview(
            platform = Platform.INSTAGRAM,
            sourceUrl = "https://www.instagram.com/p/xyz/",
            title = "Mixed carousel",
            mediaType = MediaType.CAROUSEL,
            items = listOf(videoItem, photoItem),
        )
        val state = HomeViewModel.buildResolvedPreviewState(preview, defaultSettings, 0)
            .copy(selectedPreset = DownloadPreset.VIDEO_1080P)

        val requests = HomeViewModel.buildEnqueueRequests(state, defaultSettings)
        assertEquals(DownloadPreset.VIDEO_1080P, requests[0].preset)
        assertEquals(DownloadPreset.IMAGE_ORIGINAL, requests[1].preset)
    }

    @Test
    fun `toggle and selectAll update carousel selection state`() = runTest(testDispatcher) {
        val url = "https://www.instagram.com/p/carousel/"
        val preview = MediaPreview(
            platform = Platform.INSTAGRAM,
            sourceUrl = url,
            title = "Gallery",
            mediaType = MediaType.CAROUSEL,
            items = listOf(
                MediaItem(id = "i1", index = 0, mediaType = MediaType.IMAGE, title = "1"),
                MediaItem(id = "i2", index = 1, mediaType = MediaType.IMAGE, title = "2"),
            ),
        )
        every { extractorRegistry.extractUrls(url) } returns listOf(url)
        coEvery { extractorRegistry.resolve(url, any()) } returns ExtractionResult.Success(preview)

        val draftId = viewModel.uiState.value.drafts.first().id
        viewModel.onDraftTextChanged(draftId, url)
        viewModel.resolveDraft(draftId)
        advanceUntilIdle()

        val previewId = viewModel.uiState.value.drafts.first().resolvedPreviews.single().id
        viewModel.togglePreviewItem(draftId, previewId, "i1")
        assertEquals(setOf("i2"), viewModel.uiState.value.drafts.first().resolvedPreviews.single().selectedItemIds)

        viewModel.deselectAllItems(draftId, previewId)
        assertTrue(viewModel.uiState.value.drafts.first().resolvedPreviews.single().selectedItemIds.isEmpty())

        viewModel.selectAllItems(draftId, previewId)
        assertEquals(setOf("i1", "i2"), viewModel.uiState.value.drafts.first().resolvedPreviews.single().selectedItemIds)
    }

    private fun sampleVideoPreview(url: String) = MediaPreview(
        platform = Platform.YOUTUBE,
        sourceUrl = url,
        title = "Sample video",
        author = "Creator",
        mediaType = MediaType.VIDEO,
        durationSeconds = 125L,
        items = listOf(
            MediaItem(
                id = "v1",
                index = 0,
                mediaType = MediaType.VIDEO,
                title = "Sample video",
            ),
        ),
    )
}
