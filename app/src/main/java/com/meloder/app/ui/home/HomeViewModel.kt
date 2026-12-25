package com.meloder.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.meloder.app.data.local.cookies.CookieStore
import com.meloder.app.data.local.prefs.SettingsRepository
import com.meloder.app.data.repository.DownloadRepository
import com.meloder.app.domain.model.AppSettings
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.EnqueueItemRequest
import com.meloder.app.domain.model.ExtractionError
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.ExtractionResult
import com.meloder.app.domain.model.MediaPreview
import com.meloder.app.extraction.ExtractorRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class ResolvedPreviewState(
    val id: String,
    val preview: MediaPreview,
    val selectedItemIds: Set<String>,
    val selectedPreset: DownloadPreset,
    val availablePresets: List<DownloadPreset>,
)

data class LinkErrorState(
    val url: String,
    val error: ExtractionError,
)

data class LinkDraftState(
    val id: String = UUID.randomUUID().toString(),
    val rawInput: String = "",
    val isResolving: Boolean = false,
    val resolvedPreviews: List<ResolvedPreviewState> = emptyList(),
    val errors: List<LinkErrorState> = emptyList(),
)

data class HomeUiState(
    val drafts: List<LinkDraftState> = listOf(LinkDraftState()),
    val isEnqueuing: Boolean = false,
    val feedbackMessage: String? = null,
) {
    val isResolvingAny: Boolean get() = drafts.any { it.isResolving }
    val resolvedPreviewCount: Int get() = drafts.sumOf { it.resolvedPreviews.size }
    val totalSelectedItems: Int get() = drafts.sumOf { draft ->
        draft.resolvedPreviews.sumOf { resolved ->
            resolved.preview.items.count { it.id in resolved.selectedItemIds }
        }
    }
}

sealed interface HomeEvent {
    data class Enqueued(val count: Int) : HomeEvent
    data object RequestNotificationPermission : HomeEvent
}

class HomeViewModel(
    private val extractorRegistry: ExtractorRegistry,
    private val downloadRepository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    private val cookieStore: CookieStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = _events.receiveAsFlow()

    fun onDraftTextChanged(draftId: String, text: String) {
        updateDraft(draftId) { it.copy(rawInput = text) }
    }

    fun onPasteIntoDraft(draftId: String, clipboardText: String) {
        val cleaned = clipboardText.trim()
        if (cleaned.isEmpty()) {
            _uiState.update { it.copy(feedbackMessage = "Clipboard is empty.") }
            return
        }
        updateDraft(draftId) { it.copy(rawInput = cleaned, errors = emptyList()) }
        if (extractorRegistry.extractUrls(cleaned).isNotEmpty()) {
            resolveDraft(draftId)
        }
    }

    fun addDraft() {
        _uiState.update { state ->
            state.copy(drafts = state.drafts + LinkDraftState())
        }
    }

    fun removeDraft(draftId: String) {
        _uiState.update { state ->
            val remaining = state.drafts.filterNot { it.id == draftId }
            state.copy(drafts = remaining.ifEmpty { listOf(LinkDraftState()) })
        }
    }

    fun clearDraft(draftId: String) {
        updateDraft(draftId) {
            it.copy(
                rawInput = "",
                isResolving = false,
                resolvedPreviews = emptyList(),
                errors = emptyList(),
            )
        }
    }

    fun onIncomingSharedText(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return

        val existingEmpty = _uiState.value.drafts.firstOrNull {
            it.rawInput.isBlank() && it.resolvedPreviews.isEmpty() && !it.isResolving
        }
        val targetDraftId = if (existingEmpty != null) {
            updateDraft(existingEmpty.id) {
                it.copy(rawInput = cleaned, errors = emptyList())
            }
            existingEmpty.id
        } else {
            val newDraft = LinkDraftState(rawInput = cleaned)
            _uiState.update { state -> state.copy(drafts = state.drafts + newDraft) }
            newDraft.id
        }
        resolveDraft(targetDraftId)
    }

    fun resolveDraft(draftId: String) {
        val draft = _uiState.value.drafts.firstOrNull { it.id == draftId } ?: return
        val extractedUrls = extractorRegistry.extractUrls(draft.rawInput)
        if (extractedUrls.isEmpty()) {
            updateDraft(draftId) {
                it.copy(
                    isResolving = false,
                    resolvedPreviews = emptyList(),
                    errors = listOf(
                        LinkErrorState(
                            url = draft.rawInput.trim(),
                            error = ExtractionError(
                                code = ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA,
                                message = "Paste a valid YouTube, TikTok, Instagram, X, or Threads link.",
                            ),
                        ),
                    ),
                )
            }
            return
        }

        updateDraft(draftId) {
            it.copy(isResolving = true, resolvedPreviews = emptyList(), errors = emptyList())
        }

        viewModelScope.launch {
            val settings = settingsRepository.getCurrentSettings()
            val resolvedList = mutableListOf<ResolvedPreviewState>()
            val errorList = mutableListOf<LinkErrorState>()

            extractedUrls.forEachIndexed { index, url ->
                val result = withContext(ioDispatcher) {
                    extractorRegistry.resolve(url) { platform ->
                        cookieStore.resolveCookieFileFor(platform, settings)
                    }
                }
                when (result) {
                    is ExtractionResult.Success -> {
                        resolvedList += buildResolvedPreviewState(
                            preview = result.preview,
                            settings = settings,
                            suffix = index,
                        )
                    }
                    is ExtractionResult.Failure -> {
                        errorList += LinkErrorState(url = url, error = result.error)
                    }
                }
            }

            updateDraft(draftId) {
                it.copy(
                    isResolving = false,
                    resolvedPreviews = resolvedList,
                    errors = errorList,
                )
            }
        }
    }

    fun retryError(draftId: String, url: String) {
        val draft = _uiState.value.drafts.firstOrNull { it.id == draftId } ?: return
        if (draft.isResolving) return

        updateDraft(draftId) {
            it.copy(
                isResolving = true,
                errors = it.errors.filterNot { err -> err.url == url },
            )
        }

        viewModelScope.launch {
            val settings = settingsRepository.getCurrentSettings()
            val result = withContext(ioDispatcher) {
                extractorRegistry.resolve(url) { platform ->
                    cookieStore.resolveCookieFileFor(platform, settings)
                }
            }
            updateDraft(draftId) { current ->
                when (result) {
                    is ExtractionResult.Success -> current.copy(
                        isResolving = false,
                        resolvedPreviews = current.resolvedPreviews + buildResolvedPreviewState(
                            preview = result.preview,
                            settings = settings,
                            suffix = current.resolvedPreviews.size,
                        ),
                    )
                    is ExtractionResult.Failure -> current.copy(
                        isResolving = false,
                        errors = current.errors + LinkErrorState(url = url, error = result.error),
                    )
                }
            }
        }
    }

    fun dismissError(draftId: String, url: String) {
        updateDraft(draftId) { draft ->
            draft.copy(errors = draft.errors.filterNot { it.url == url })
        }
    }

    fun dismissPreview(draftId: String, previewId: String) {
        updateDraft(draftId) { draft ->
            draft.copy(resolvedPreviews = draft.resolvedPreviews.filterNot { it.id == previewId })
        }
    }

    fun togglePreviewItem(draftId: String, previewId: String, itemId: String) {
        updatePreview(draftId, previewId) { state ->
            val updated = if (itemId in state.selectedItemIds) {
                state.selectedItemIds - itemId
            } else {
                state.selectedItemIds + itemId
            }
            state.copy(selectedItemIds = updated)
        }
    }

    fun selectAllItems(draftId: String, previewId: String) {
        updatePreview(draftId, previewId) { state ->
            state.copy(selectedItemIds = state.preview.items.map { it.id }.toSet())
        }
    }

    fun deselectAllItems(draftId: String, previewId: String) {
        updatePreview(draftId, previewId) { state ->
            state.copy(selectedItemIds = emptySet())
        }
    }

    fun selectPreset(draftId: String, previewId: String, preset: DownloadPreset) {
        updatePreview(draftId, previewId) { state ->
            if (preset in state.availablePresets) {
                state.copy(selectedPreset = preset)
            } else {
                state
            }
        }
    }

    fun enqueuePreview(draftId: String, previewId: String) {
        val draft = _uiState.value.drafts.firstOrNull { it.id == draftId } ?: return
        val resolved = draft.resolvedPreviews.firstOrNull { it.id == previewId } ?: return
        if (_uiState.value.isEnqueuing) return

        viewModelScope.launch {
            _uiState.update { it.copy(isEnqueuing = true) }
            try {
                val settings = settingsRepository.getCurrentSettings()
                val requests = buildEnqueueRequests(resolved, settings)
                if (requests.isEmpty()) {
                    _uiState.update {
                        it.copy(isEnqueuing = false, feedbackMessage = "Select at least one item to download.")
                    }
                    return@launch
                }
                _events.send(HomeEvent.RequestNotificationPermission)
                val ids = downloadRepository.enqueuePreview(resolved.preview, requests)
                updateDraft(draftId) { current ->
                    val remainingPreviews = current.resolvedPreviews.filterNot { it.id == previewId }
                    if (remainingPreviews.isEmpty() && current.errors.isEmpty()) {
                        current.copy(rawInput = "", resolvedPreviews = emptyList())
                    } else {
                        current.copy(resolvedPreviews = remainingPreviews)
                    }
                }
                val message = if (ids.size == 1) "Queued 1 download" else "Queued ${ids.size} downloads"
                _uiState.update { it.copy(isEnqueuing = false, feedbackMessage = message) }
                _events.send(HomeEvent.Enqueued(ids.size))
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isEnqueuing = false,
                        feedbackMessage = t.message ?: "Failed to queue download.",
                    )
                }
            }
        }
    }

    fun enqueueAllPreviews() {
        val currentDrafts = _uiState.value.drafts
        if (_uiState.value.isEnqueuing) return
        val resolvedPairs = currentDrafts.flatMap { draft ->
            draft.resolvedPreviews.map { resolved -> draft.id to resolved }
        }
        if (resolvedPairs.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isEnqueuing = true) }
            try {
                val settings = settingsRepository.getCurrentSettings()
                val entries = resolvedPairs.mapNotNull { (_, resolved) ->
                    val requests = buildEnqueueRequests(resolved, settings)
                    if (requests.isEmpty()) null else resolved.preview to requests
                }
                if (entries.isEmpty()) {
                    _uiState.update {
                        it.copy(isEnqueuing = false, feedbackMessage = "Select at least one item to download.")
                    }
                    return@launch
                }
                _events.send(HomeEvent.RequestNotificationPermission)
                val ids = downloadRepository.enqueueBatchPreviews(entries)
                _uiState.update { state ->
                    val clearedDrafts = state.drafts.mapNotNull { draft ->
                        if (draft.errors.isNotEmpty()) {
                            draft.copy(resolvedPreviews = emptyList())
                        } else {
                            null
                        }
                    }.ifEmpty { listOf(LinkDraftState()) }
                    state.copy(
                        drafts = clearedDrafts,
                        isEnqueuing = false,
                        feedbackMessage = if (ids.size == 1) "Queued 1 download" else "Queued ${ids.size} downloads",
                    )
                }
                _events.send(HomeEvent.Enqueued(ids.size))
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isEnqueuing = false,
                        feedbackMessage = t.message ?: "Failed to queue downloads.",
                    )
                }
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    private fun updateDraft(draftId: String, transform: (LinkDraftState) -> LinkDraftState) {
        _uiState.update { state ->
            state.copy(
                drafts = state.drafts.map { draft ->
                    if (draft.id == draftId) transform(draft) else draft
                },
            )
        }
    }

    private fun updatePreview(
        draftId: String,
        previewId: String,
        transform: (ResolvedPreviewState) -> ResolvedPreviewState,
    ) {
        updateDraft(draftId) { draft ->
            draft.copy(
                resolvedPreviews = draft.resolvedPreviews.map { preview ->
                    if (preview.id == previewId) transform(preview) else preview
                },
            )
        }
    }

    companion object {
        internal fun buildResolvedPreviewState(
            preview: MediaPreview,
            settings: AppSettings,
            @Suppress("UNUSED_PARAMETER") suffix: Int,
        ): ResolvedPreviewState {
            val available = computeAvailablePresets(preview)
            val preferred = DownloadPreset.defaultFor(preview.mediaType, settings)
            val initialPreset = if (preferred in available) preferred else available.first()
            return ResolvedPreviewState(
                id = "${preview.canonicalUrl}#${UUID.randomUUID()}",
                preview = preview,
                selectedItemIds = preview.items.map { it.id }.toSet(),
                selectedPreset = initialPreset,
                availablePresets = available,
            )
        }

        internal fun computeAvailablePresets(preview: MediaPreview): List<DownloadPreset> {
            val union = preview.items
                .flatMap { it.supportedPresets }
                .toSet()
            val ordered = DownloadPreset.entries.filter { it in union }
            return ordered.ifEmpty { DownloadPreset.availableFor(preview.mediaType) }
        }

        internal fun buildEnqueueRequests(
            resolved: ResolvedPreviewState,
            settings: AppSettings,
        ): List<EnqueueItemRequest> = resolved.preview.items
            .filter { it.id in resolved.selectedItemIds }
            .map { item ->
                val allowed = item.supportedPresets.ifEmpty { DownloadPreset.availableFor(item.mediaType) }
                val effectivePreset = when {
                    resolved.selectedPreset in allowed -> resolved.selectedPreset
                    else -> {
                        val fallback = DownloadPreset.defaultFor(item.mediaType, settings)
                        if (fallback in allowed) fallback else allowed.first()
                    }
                }
                EnqueueItemRequest(item = item, preset = effectivePreset)
            }

        fun factory(
            extractorRegistry: ExtractorRegistry,
            downloadRepository: DownloadRepository,
            settingsRepository: SettingsRepository,
            cookieStore: CookieStore,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(
                extractorRegistry = extractorRegistry,
                downloadRepository = downloadRepository,
                settingsRepository = settingsRepository,
                cookieStore = cookieStore,
            ) as T
        }
    }
}
