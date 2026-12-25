package com.meloder.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.meloder.app.ui.theme.LocalReducedMotion
import com.meloder.app.ui.theme.LocalReducedTransparency
import com.meloder.app.ui.theme.MeloderColors
import com.meloder.app.ui.theme.MeloderText

private val PillShape = RoundedCornerShape(50)
private const val BottomBarHeightDp = 56

/**
 * Primary Threads-style inverted pill button: off-white fill (#F5F5F5) with true-black label.
 * Keeps a compact visual pill while guaranteeing a minimum 48dp touch target.
 */
@Composable
fun MeloderPrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
) {
    val interactive = enabled && !isLoading
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = interactive,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .alpha(if (!enabled) 0.35f else if (pressed) 0.8f else 1f)
                .clip(PillShape)
                .background(MeloderColors.TextPrimary)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = MeloderColors.Canvas,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(
                    text = text,
                    style = MeloderText.Button,
                    color = MeloderColors.Canvas,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Secondary outlined monochrome pill button with a guaranteed 48dp minimum touch target.
 */
@Composable
fun MeloderSecondaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val borderColor = if (selected) MeloderColors.TextPrimary else MeloderColors.ThreadLine
    val containerColor = when {
        selected -> MeloderColors.Surface2
        pressed -> MeloderColors.Surface1
        else -> Color.Transparent
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 38.dp)
                .alpha(if (!enabled) 0.4f else if (pressed) 0.85f else 1f)
                .clip(PillShape)
                .background(containerColor)
                .border(width = 1.dp, color = borderColor, shape = PillShape)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MeloderText.SecondaryBtn,
                color = MeloderColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Horizontally scrollable monochrome pill chip row with 48dp interactive hit targets
 * and proper tab-group semantics for TalkBack.
 */
@Composable
fun <T> MeloderFilterChipRow(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
) {
    val reducedMotion = LocalReducedMotion.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val isSelected = item == selected
            val targetBg = if (isSelected) MeloderColors.TextPrimary else Color.Transparent
            val targetFg = if (isSelected) MeloderColors.Canvas else MeloderColors.TextPrimary
            val targetBorder = if (isSelected) MeloderColors.TextPrimary else MeloderColors.ThreadLine

            val backgroundColor by animateColorAsState(
                targetValue = targetBg,
                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
                label = "meloderChipBg",
            )
            val contentColor by animateColorAsState(
                targetValue = targetFg,
                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
                label = "meloderChipFg",
            )
            val borderColor by animateColorAsState(
                targetValue = targetBorder,
                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
                label = "meloderChipBorder",
            )

            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .selectable(
                        selected = isSelected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(item) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(PillShape)
                        .background(backgroundColor)
                        .border(width = 1.dp, color = borderColor, shape = PillShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(item),
                        style = MeloderText.FilterChip,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Draws the signature 1dp vertical thread rule behind a row using measured draw-time bounds,
 * avoiding `Modifier.weight(1f)` crashes inside scrollable or unbounded containers.
 */
fun Modifier.meloderThreadLine(
    lineColor: Color = MeloderColors.ThreadLine,
    strokeWidth: Dp = 1.dp,
    horizontalCenterOffset: Dp = 34.dp,
    topOffset: Dp = 56.dp,
    bottomInset: Dp = 8.dp,
): Modifier = drawBehind {
    val startY = topOffset.toPx()
    val endY = size.height - bottomInset.toPx()
    if (endY > startY) {
        val x = horizontalCenterOffset.toPx()
        drawLine(
            color = lineColor,
            start = Offset(x = x, y = startY),
            end = Offset(x = x, y = endY),
            strokeWidth = strokeWidth.toPx(),
            cap = StrokeCap.Square,
        )
    }
}

/**
 * Standalone decorative vertical thread connector drawn strictly with [drawBehind]
 * (never `Modifier.weight(1f)`) and hidden from TalkBack semantics.
 */
@Composable
fun MeloderThreadConnector(
    modifier: Modifier = Modifier,
    color: Color = MeloderColors.ThreadLine,
    strokeWidth: Dp = 1.dp,
    minHeight: Dp = 20.dp,
) {
    Spacer(
        modifier = modifier
            .width(strokeWidth)
            .defaultMinSize(minHeight = minHeight)
            .clearAndSetSemantics {}
            .drawBehind {
                val centerX = size.width / 2f
                drawLine(
                    color = color,
                    start = Offset(x = centerX, y = 0f),
                    end = Offset(x = centerX, y = size.height),
                    strokeWidth = strokeWidth.toPx(),
                    cap = StrokeCap.Square,
                )
            },
    )
}

enum class MeloderTab(
    val label: String,
    val outlinedIcon: ImageVector,
    val filledIcon: ImageVector,
) {
    HOME(
        label = "Home",
        outlinedIcon = Icons.Outlined.Home,
        filledIcon = Icons.Filled.Home,
    ),
    DOWNLOADS(
        label = "Downloads",
        outlinedIcon = Icons.Outlined.Download,
        filledIcon = Icons.Filled.Download,
    ),
    SETTINGS(
        label = "Settings",
        outlinedIcon = Icons.Outlined.Settings,
        filledIcon = Icons.Filled.Settings,
    ),
}

/**
 * Icon-only 3-tab monochrome bottom navigation bar (no labels, no Material pill indicator).
 * Uses translucent true black at 90% opacity unless reduced transparency or motion is active.
 */
@Composable
fun MeloderBottomBar(
    selectedTab: MeloderTab,
    onSelect: (MeloderTab) -> Unit,
    modifier: Modifier = Modifier,
    activeDownloadCount: Int = 0,
) {
    val reducedTransparency = LocalReducedTransparency.current
    val reducedMotion = LocalReducedMotion.current
    val containerColor = if (reducedTransparency || reducedMotion) {
        MeloderColors.Canvas
    } else {
        MeloderColors.Canvas.copy(alpha = 0.9f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = containerColor,
        contentColor = MeloderColors.TextPrimary,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.navigationBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    )
                    .height(BottomBarHeightDp.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MeloderTab.entries.forEach { tab ->
                    val isSelected = tab == selectedTab
                    val showBadge = tab == MeloderTab.DOWNLOADS && activeDownloadCount > 0
                    val tabDescription = if (showBadge) {
                        "${tab.label}, $activeDownloadCount active"
                    } else {
                        tab.label
                    }
                    val iconTint = if (isSelected) {
                        MeloderColors.TextPrimary
                    } else {
                        MeloderColors.TextSecondary
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics { contentDescription = tabDescription }
                            .selectable(
                                selected = isSelected,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(tab) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isSelected) tab.filledIcon else tab.outlinedIcon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(26.dp),
                            )
                            if (showBadge) {
                                val badgeText = if (activeDownloadCount > 9) "9+" else "$activeDownloadCount"
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 8.dp, y = (-5).dp)
                                        .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                                        .clip(PillShape)
                                        .background(MeloderColors.TextPrimary)
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = badgeText,
                                        style = MeloderText.Badge,
                                        color = MeloderColors.Canvas,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
