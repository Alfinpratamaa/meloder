package com.meloder.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.meloder.app.domain.model.DownloadFilter
import com.meloder.app.domain.model.Platform
import com.meloder.app.ui.components.MeloderBottomBar
import com.meloder.app.ui.components.MeloderFilterChipRow
import com.meloder.app.ui.components.MeloderPrimaryPill
import com.meloder.app.ui.components.MeloderSecondaryPill
import com.meloder.app.ui.components.MeloderTab
import com.meloder.app.ui.components.meloderThreadLine
import com.meloder.app.ui.theme.LocalReducedMotion
import com.meloder.app.ui.theme.MeloderColors
import com.meloder.app.ui.theme.MeloderText
import com.meloder.app.ui.theme.MeloderTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        setContent {
            MeloderTheme {
                MeloderShell()
            }
        }
    }
}

@Composable
private fun MeloderShell() {
    var selectedTab by rememberSaveable { mutableStateOf(MeloderTab.HOME) }
    val reducedMotion = LocalReducedMotion.current

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(MeloderColors.Canvas),
        containerColor = MeloderColors.Canvas,
        contentColor = MeloderColors.TextPrimary,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MeloderTopBar(title = if (selectedTab == MeloderTab.HOME) "Meloder" else selectedTab.label)
        },
        bottomBar = {
            MeloderBottomBar(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it },
                activeDownloadCount = 0,
            )
        },
    ) { innerPadding ->
        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = if (reducedMotion) 0 else 150),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            label = "meloderTabCrossfade",
        ) { tab ->
            when (tab) {
                MeloderTab.HOME -> HomePlaceholder(
                    onOpenDownloads = { selectedTab = MeloderTab.DOWNLOADS },
                )
                MeloderTab.DOWNLOADS -> DownloadsPlaceholder()
                MeloderTab.SETTINGS -> SettingsPlaceholder()
            }
        }
    }
}

@Composable
private fun MeloderTopBar(title: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MeloderColors.Canvas)
            .windowInsetsPadding(
                WindowInsets.statusBars
                    .union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                style = MeloderText.ScreenTitle,
                color = MeloderColors.TextPrimary,
                maxLines = 1,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
    }
}

@Composable
private fun HomePlaceholder(onOpenDownloads: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        ThreadShellRow(
            icon = Icons.Outlined.Link,
            title = "Paste a link",
            subtitle = "On-device media inspector and downloader.",
            showThreadLine = true,
        ) {
            Text(
                text = Platform.entries.joinToString(" · ") { it.displayName },
                style = MeloderText.Handle,
                color = MeloderColors.TextSecondaryOnCanvas,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MeloderPrimaryPill(
                    text = "Inspect",
                    onClick = {},
                    enabled = false,
                )
                MeloderSecondaryPill(
                    text = "Queue",
                    onClick = onOpenDownloads,
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
    }
}

@Composable
private fun DownloadsPlaceholder() {
    var selectedFilter by rememberSaveable { mutableStateOf(DownloadFilter.ALL) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        MeloderFilterChipRow(
            items = DownloadFilter.entries,
            selected = selectedFilter,
            label = { it.label },
            onSelect = { selectedFilter = it },
        )
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
        ThreadShellRow(
            icon = Icons.Outlined.Download,
            title = "No ${selectedFilter.label.lowercase()} downloads",
            subtitle = "Queued, active, and completed media will appear here.",
            showThreadLine = false,
        )
    }
}

@Composable
private fun SettingsPlaceholder() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        ThreadShellRow(
            icon = Icons.Outlined.Settings,
            title = "Preferences",
            subtitle = "Quality defaults, concurrency, cookies, and engine updates.",
            showThreadLine = false,
        )
        HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
    }
}

@Composable
private fun ThreadShellRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showThreadLine: Boolean,
    content: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (showThreadLine) {
                    Modifier.meloderThreadLine(
                        horizontalCenterOffset = 34.dp,
                        topOffset = 56.dp,
                        bottomInset = 12.dp,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 16.dp),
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
                imageVector = icon,
                contentDescription = null,
                tint = MeloderColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MeloderText.DisplayName,
                color = MeloderColors.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MeloderText.PostBody,
                color = MeloderColors.TextSecondaryOnCanvas,
            )
            content()
        }
    }
}
