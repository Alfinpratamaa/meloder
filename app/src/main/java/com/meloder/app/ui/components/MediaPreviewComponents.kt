package com.meloder.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GifBox
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.ExtractionError
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.MediaItem
import com.meloder.app.domain.model.MediaPreview
import com.meloder.app.domain.model.MediaType
import com.meloder.app.ui.theme.LocalReducedMotion
import com.meloder.app.ui.theme.MeloderColors
import com.meloder.app.ui.theme.MeloderText
import java.util.Locale

private val CardShape = RoundedCornerShape(16.dp)
private val ThumbShape = RoundedCornerShape(10.dp)
private val TagShape = RoundedCornerShape(6.dp)

@Composable
fun MeloderAsyncThumbnail(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    headers: Map<String, String> = emptyMap(),
    fallbackIcon: ImageVector = Icons.Outlined.Movie,
    targetWidthPx: Int = 320,
    targetHeightPx: Int = 320,
) {
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current

    if (url.isNullOrBlank()) {
        Box(
            modifier = modifier
                .background(MeloderColors.Surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = contentDescription,
                tint = MeloderColors.TextSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    } else {
        val request = remember(context, url, headers, targetWidthPx, targetHeightPx, reducedMotion) {
            ImageRequest.Builder(context)
                .data(url)
                .size(targetWidthPx, targetHeightPx)
                .crossfade(!reducedMotion)
                .apply {
                    if (headers.isNotEmpty()) {
                        val networkHeaders = NetworkHeaders.Builder()
                            .apply {
                                headers.forEach { (key, value) -> set(key, value) }
                            }
                            .build()
                        httpHeaders(networkHeaders)
                    }
                }
                .build()
        }

        Box(modifier = modifier.background(MeloderColors.Surface2)) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun MediaPreviewCard(
    preview: MediaPreview,
    selectedItemIds: Set<String>,
    selectedPreset: DownloadPreset,
    availablePresets: List<DownloadPreset>,
    isEnqueuing: Boolean,
    onToggleItem: (String) -> Unit,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    onSelectPreset: (DownloadPreset) -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    val selectedCount = preview.items.count { it.id in selectedItemIds }
    val allSelected = preview.items.isNotEmpty() && selectedCount == preview.items.size
    val metaLabel = buildMediaMetaLabel(preview)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(MeloderColors.Surface1)
            .border(1.dp, MeloderColors.Divider, CardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Platform + media badge header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetaTag(text = preview.platform.displayName)
            MetaTag(text = metaLabel, muted = true)
            Spacer(modifier = Modifier.weight(1f))
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss preview",
                        tint = MeloderColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Thumbnail + title + author
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val heroHeaders = remember(preview.thumbnailHeaders, preview.items) {
                preview.thumbnailHeaders.ifEmpty {
                    preview.items.firstOrNull()?.requestHeaders.orEmpty()
                }
            }
            MeloderAsyncThumbnail(
                url = preview.thumbnailUrl ?: preview.items.firstOrNull()?.thumbnailUrl,
                headers = heroHeaders,
                contentDescription = preview.title,
                fallbackIcon = mediaTypeIcon(preview.mediaType),
                targetWidthPx = 720,
                targetHeightPx = 720,
                modifier = Modifier
                    .size(76.dp)
                    .clip(ThumbShape)
                    .border(1.dp, MeloderColors.Divider, ThumbShape),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = preview.title.ifBlank { "${preview.platform.displayName} media" },
                    style = MeloderText.DisplayName,
                    color = MeloderColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val authorLine = formatAuthorLine(preview.author, preview.authorHandle)
                if (authorLine != null) {
                    Text(
                        text = authorLine,
                        style = MeloderText.Handle,
                        color = MeloderColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Carousel item selector grid (nested safely inside Column via chunked rows)
        if (preview.isCarousel) {
            HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "$selectedCount of ${preview.items.size} selected",
                    style = MeloderText.Caption,
                    color = MeloderColors.TextSecondary,
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(
                            role = Role.Button,
                            onClick = if (allSelected) onDeselectAll else onSelectAll,
                        )
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (allSelected) "Deselect all" else "Select all",
                        style = MeloderText.SecondaryBtn,
                        color = MeloderColors.TextPrimary,
                    )
                }
            }

            val itemRows = remember(preview.items) { preview.items.chunked(3) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemRows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { item ->
                            CarouselItemTile(
                                item = item,
                                fallbackHeaders = preview.thumbnailHeaders,
                                selected = item.id in selectedItemIds,
                                onToggle = { onToggleItem(item.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Quality / Format preset picker
        if (availablePresets.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Format",
                    style = MeloderText.Caption,
                    color = MeloderColors.TextSecondary,
                )
                MeloderFilterChipRow(
                    items = availablePresets,
                    selected = selectedPreset,
                    label = { it.label },
                    onSelect = onSelectPreset,
                    contentPadding = PaddingValues(horizontal = 0.dp),
                )
                if (selectedPreset == DownloadPreset.GIF_CONVERT) {
                    Text(
                        text = "Converted on-device to looping .gif (larger than MP4).",
                        style = MeloderText.Caption,
                        color = MeloderColors.TextSecondary,
                    )
                }
            }
        }

        // Primary CTA
        val downloadLabel = when {
            preview.isCarousel && selectedCount > 0 -> "Download ($selectedCount)"
            preview.isCarousel -> "Select items"
            else -> "Download ${selectedPreset.label}"
        }
        MeloderPrimaryPill(
            text = downloadLabel,
            onClick = onDownload,
            enabled = selectedCount > 0,
            isLoading = isEnqueuing,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CarouselItemTile(
    item: MediaItem,
    fallbackHeaders: Map<String, String>,
    selected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = "Item ${item.index + 1}, ${item.mediaType.name.lowercase(Locale.ROOT)}"
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(ThumbShape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MeloderColors.TextPrimary else MeloderColors.Divider,
                shape = ThumbShape,
            )
            .semantics { contentDescription = label }
            .toggleable(
                value = selected,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            ),
    ) {
        val tileHeaders = remember(item.requestHeaders, fallbackHeaders) {
            item.requestHeaders.ifEmpty { fallbackHeaders }
        }
        MeloderAsyncThumbnail(
            url = item.thumbnailUrl ?: item.directMediaUrl,
            headers = tileHeaders,
            contentDescription = null,
            fallbackIcon = mediaTypeIcon(item.mediaType),
            targetWidthPx = 320,
            targetHeightPx = 320,
            modifier = Modifier.fillMaxSize(),
        )

        if (!selected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .clip(TagShape)
                .background(Color(0xCC000000))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
            Text(
                text = when (item.mediaType) {
                    MediaType.VIDEO -> "VID"
                    MediaType.AUDIO -> "AUD"
                    MediaType.GIF -> "GIF"
                    MediaType.IMAGE, MediaType.CAROUSEL -> "IMG"
                },
                style = MeloderText.Badge,
                color = MeloderColors.TextPrimary,
            )
        }

        Icon(
            imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) MeloderColors.TextPrimary else Color(0xCCFFFFFF),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(20.dp),
        )
    }
}

@Composable
fun ErrorBannerCard(
    error: ExtractionError,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
    onOpenSettings: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(MeloderColors.Surface1)
            .border(1.dp, MeloderColors.Divider, CardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MeloderColors.ErrorRed),
            )
            Text(
                text = errorHeadline(error.code),
                style = MeloderText.DisplayName,
                color = MeloderColors.TextPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss error",
                        tint = MeloderColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (!sourceLabel.isNullOrBlank()) {
            Text(
                text = sourceLabel,
                style = MeloderText.Caption,
                color = MeloderColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Text(
            text = error.message,
            style = MeloderText.QuotedBody,
            color = MeloderColors.TextPrimary,
        )

        if (!error.technicalDetails.isNullOrBlank()) {
            Text(
                text = error.technicalDetails.orEmpty(),
                style = MeloderText.Caption,
                color = MeloderColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val showSettings = (error.suggestCookies || error.suggestEngineUpdate) && onOpenSettings != null
        if (showSettings || onRetry != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onRetry != null) {
                    MeloderSecondaryPill(
                        text = "Retry",
                        onClick = onRetry,
                    )
                }
                if (showSettings) {
                    MeloderSecondaryPill(
                        text = if (error.suggestEngineUpdate && !error.suggestCookies) {
                            "Update Engine"
                        } else {
                            "Open Settings"
                        },
                        onClick = onOpenSettings!!,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MetaTag(
    text: String,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
) {
    Box(
        modifier = modifier
            .clip(TagShape)
            .background(MeloderColors.Surface2)
            .border(1.dp, MeloderColors.Divider, TagShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MeloderText.Caption,
            color = if (muted) MeloderColors.TextSecondary else MeloderColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun mediaTypeIcon(type: MediaType): ImageVector = when (type) {
    MediaType.VIDEO -> Icons.Outlined.Movie
    MediaType.AUDIO -> Icons.Outlined.Audiotrack
    MediaType.IMAGE, MediaType.CAROUSEL -> Icons.Outlined.Image
    MediaType.GIF -> Icons.Outlined.GifBox
}

internal fun errorHeadline(code: ExtractionErrorCode): String = when (code) {
    ExtractionErrorCode.PRIVATE -> "Private content"
    ExtractionErrorCode.DELETED_OR_UNAVAILABLE -> "Unavailable"
    ExtractionErrorCode.LOGIN_REQUIRED -> "Sign-in required"
    ExtractionErrorCode.AGE_OR_NSFW_GATED -> "Age-restricted"
    ExtractionErrorCode.MEMBERS_OR_SUBSCRIPTION_ONLY -> "Members only"
    ExtractionErrorCode.GEO_RESTRICTED -> "Region restricted"
    ExtractionErrorCode.RATE_LIMITED_OR_BOT_CHECK -> "Rate limited"
    ExtractionErrorCode.DRM_PROTECTED -> "DRM protected"
    ExtractionErrorCode.LIVE_OR_UPCOMING -> "Live or upcoming"
    ExtractionErrorCode.UNSUPPORTED_URL_OR_MEDIA -> "Unsupported link"
    ExtractionErrorCode.SCHEMA_DRIFT -> "Extractor out of date"
    ExtractionErrorCode.NETWORK_ERROR -> "Network error"
    ExtractionErrorCode.ENGINE_ERROR -> "Engine error"
}

private fun buildMediaMetaLabel(preview: MediaPreview): String {
    val typeLabel = when {
        preview.isCarousel -> "${preview.items.size} items"
        preview.mediaType == MediaType.GIF -> "GIF"
        preview.mediaType == MediaType.IMAGE -> "Image"
        preview.mediaType == MediaType.AUDIO -> "Audio"
        else -> "Video"
    }
    val duration = preview.durationSeconds?.takeIf { it > 0L }?.let { formatDuration(it) }
    return if (duration != null) "$typeLabel · $duration" else typeLabel
}

private fun formatAuthorLine(author: String?, handle: String?): String? {
    val cleanAuthor = author?.trim().takeUnless { it.isNullOrEmpty() }
    val cleanHandle = handle?.trim()?.removePrefix("@").takeUnless { it.isNullOrEmpty() }
    return when {
        cleanAuthor != null && cleanHandle != null && !cleanAuthor.equals(cleanHandle, ignoreCase = true) ->
            "$cleanAuthor · @$cleanHandle"
        cleanAuthor != null -> cleanAuthor
        cleanHandle != null -> "@$cleanHandle"
        else -> null
    }
}

internal fun formatDuration(totalSeconds: Long): String {
    val clamped = totalSeconds.coerceAtLeast(0L)
    val hours = clamped / 3600L
    val minutes = (clamped % 3600L) / 60L
    val seconds = clamped % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return if (unitIndex == 0) {
        String.format(Locale.US, "%.0f %s", value, units[unitIndex])
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unitIndex])
    }
}

internal fun formatEta(seconds: Long): String {
    val clamped = seconds.coerceAtLeast(0L)
    return if (clamped < 60L) "${clamped}s left" else "${formatDuration(clamped)} left"
}
