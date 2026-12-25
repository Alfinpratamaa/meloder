package com.meloder.app.ui.home

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meloder.app.domain.model.Platform
import com.meloder.app.ui.components.ErrorBannerCard
import com.meloder.app.ui.components.MediaPreviewCard
import com.meloder.app.ui.components.MeloderPrimaryPill
import com.meloder.app.ui.components.MeloderSecondaryPill
import com.meloder.app.ui.components.meloderThreadLine
import com.meloder.app.ui.theme.MeloderColors
import com.meloder.app.ui.theme.MeloderText

private val StatusCardShape = RoundedCornerShape(14.dp)

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MeloderColors.Canvas)
            .imePadding(),
    ) {
        if (uiState.feedbackMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MeloderColors.Surface1)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = uiState.feedbackMessage.orEmpty(),
                    style = MeloderText.QuotedBody,
                    color = MeloderColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                MeloderSecondaryPill(
                    text = "View",
                    onClick = {
                        viewModel.clearFeedback()
                        onOpenDownloads()
                    },
                )
                IconButton(
                    onClick = viewModel::clearFeedback,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss message",
                        tint = MeloderColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            itemsIndexed(
                items = uiState.drafts,
                key = { _, draft -> draft.id },
                contentType = { _, _ -> "link_draft" },
            ) { index, draft ->
                val hasNext = index < uiState.drafts.lastIndex ||
                    draft.rawInput.isNotBlank() ||
                    draft.resolvedPreviews.isNotEmpty() ||
                    draft.errors.isNotEmpty()

                DraftThreadRow(
                    draft = draft,
                    showRemoveButton = uiState.drafts.size > 1,
                    showThreadLine = hasNext,
                    isEnqueuing = uiState.isEnqueuing,
                    onInputChange = { viewModel.onDraftTextChanged(draft.id, it) },
                    onPasteClick = {
                        val text = readClipboardText(context)
                        viewModel.onPasteIntoDraft(draft.id, text)
                    },
                    onInspectClick = { viewModel.resolveDraft(draft.id) },
                    onClearClick = { viewModel.clearDraft(draft.id) },
                    onRemoveClick = { viewModel.removeDraft(draft.id) },
                    onRetryError = { url -> viewModel.retryError(draft.id, url) },
                    onDismissError = { url -> viewModel.dismissError(draft.id, url) },
                    onOpenSettings = onOpenSettings,
                    onToggleItem = { previewId, itemId ->
                        viewModel.togglePreviewItem(draft.id, previewId, itemId)
                    },
                    onSelectAll = { previewId -> viewModel.selectAllItems(draft.id, previewId) },
                    onDeselectAll = { previewId -> viewModel.deselectAllItems(draft.id, previewId) },
                    onSelectPreset = { previewId, preset ->
                        viewModel.selectPreset(draft.id, previewId, preset)
                    },
                    onDownloadPreview = { previewId -> viewModel.enqueuePreview(draft.id, previewId) },
                    onDismissPreview = { previewId -> viewModel.dismissPreview(draft.id, previewId) },
                )
            }

            item(key = "add_link_row", contentType = "add_link_row") {
                AddLinkThreadRow(onAdd = viewModel::addDraft)
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Supports ${Platform.entries.joinToString(" · ") { it.displayName }}",
                    style = MeloderText.Caption,
                    color = MeloderColors.TextSecondaryOnCanvas,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        if (uiState.resolvedPreviewCount > 1) {
            HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MeloderColors.Canvas)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                MeloderPrimaryPill(
                    text = "Download all (${uiState.totalSelectedItems})",
                    onClick = viewModel::enqueueAllPreviews,
                    enabled = uiState.totalSelectedItems > 0,
                    isLoading = uiState.isEnqueuing,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DraftThreadRow(
    draft: LinkDraftState,
    showRemoveButton: Boolean,
    showThreadLine: Boolean,
    isEnqueuing: Boolean,
    onInputChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onInspectClick: () -> Unit,
    onClearClick: () -> Unit,
    onRemoveClick: () -> Unit,
    onRetryError: (String) -> Unit,
    onDismissError: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleItem: (previewId: String, itemId: String) -> Unit,
    onSelectAll: (previewId: String) -> Unit,
    onDeselectAll: (previewId: String) -> Unit,
    onSelectPreset: (previewId: String, preset: com.meloder.app.domain.model.DownloadPreset) -> Unit,
    onDownloadPreview: (previewId: String) -> Unit,
    onDismissPreview: (previewId: String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (showThreadLine) {
                    Modifier.meloderThreadLine(
                        horizontalCenterOffset = 34.dp,
                        topOffset = 56.dp,
                        bottomInset = 0.dp,
                    )
                } else {
                    Modifier
                },
            )
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MeloderColors.Surface1)
                .border(1.dp, MeloderColors.Divider, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Link,
                contentDescription = null,
                tint = MeloderColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Link",
                    style = MeloderText.DisplayName,
                    color = MeloderColors.TextPrimary,
                )
                if (showRemoveButton) {
                    IconButton(
                        onClick = onRemoveClick,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Remove link",
                            tint = MeloderColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            BasicTextField(
                value = draft.rawInput,
                onValueChange = onInputChange,
                textStyle = MeloderText.ComposePlaceholder.copy(color = MeloderColors.TextPrimary),
                cursorBrush = SolidColor(MeloderColors.TextPrimary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp),
                decorationBox = { innerTextField ->
                    if (draft.rawInput.isEmpty()) {
                        Text(
                            text = "Paste a link or multiple links...",
                            style = MeloderText.ComposePlaceholder,
                            color = MeloderColors.TextSecondaryOnCanvas,
                        )
                    }
                    innerTextField()
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MeloderPrimaryPill(
                    text = "Inspect",
                    onClick = onInspectClick,
                    enabled = draft.rawInput.isNotBlank(),
                    isLoading = draft.isResolving,
                )
                MeloderSecondaryPill(
                    text = "Paste",
                    onClick = onPasteClick,
                    enabled = !draft.isResolving,
                )
                if (draft.rawInput.isNotBlank() || draft.resolvedPreviews.isNotEmpty() || draft.errors.isNotEmpty()) {
                    MeloderSecondaryPill(
                        text = "Clear",
                        onClick = onClearClick,
                        enabled = !draft.isResolving,
                    )
                }
            }

            if (draft.isResolving) {
                ResolvingPreviewCard()
            }

            draft.errors.forEach { errState ->
                ErrorBannerCard(
                    error = errState.error,
                    sourceLabel = errState.url.takeIf { it.isNotBlank() },
                    onOpenSettings = onOpenSettings,
                    onRetry = errState.url.takeIf { it.isNotBlank() }?.let { url ->
                        { onRetryError(url) }
                    },
                    onDismiss = { onDismissError(errState.url) },
                )
            }

            draft.resolvedPreviews.forEach { resolved ->
                MediaPreviewCard(
                    preview = resolved.preview,
                    selectedItemIds = resolved.selectedItemIds,
                    selectedPreset = resolved.selectedPreset,
                    availablePresets = resolved.availablePresets,
                    isEnqueuing = isEnqueuing,
                    onToggleItem = { itemId -> onToggleItem(resolved.id, itemId) },
                    onSelectAll = { onSelectAll(resolved.id) },
                    onDeselectAll = { onDeselectAll(resolved.id) },
                    onSelectPreset = { preset -> onSelectPreset(resolved.id, preset) },
                    onDownload = { onDownloadPreview(resolved.id) },
                    onDismiss = { onDismissPreview(resolved.id) },
                )
            }
        }
    }
}

@Composable
private fun ResolvingPreviewCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StatusCardShape)
            .background(MeloderColors.Surface1)
            .border(1.dp, MeloderColors.Divider, StatusCardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Inspecting link...",
            style = MeloderText.QuotedBody,
            color = MeloderColors.TextSecondary,
        )
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = MeloderColors.TextPrimary,
            trackColor = MeloderColors.Divider,
        )
    }
}

@Composable
private fun AddLinkThreadRow(onAdd: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onAdd)
            .padding(start = 24.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(1.dp, MeloderColors.ThreadLine, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = MeloderColors.TextSecondaryOnCanvas,
                modifier = Modifier.size(12.dp),
            )
        }
        Text(
            text = "Add another link",
            style = MeloderText.Handle,
            color = MeloderColors.TextSecondaryOnCanvas,
        )
    }
}

private fun readClipboardText(context: Context): String {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return ""
    val clip = manager.primaryClip ?: return ""
    if (clip.itemCount == 0) return ""
    return clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
}
