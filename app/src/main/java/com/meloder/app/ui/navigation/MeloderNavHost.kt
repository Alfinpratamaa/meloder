package com.meloder.app.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meloder.app.di.AppContainer
import com.meloder.app.ui.components.MeloderBottomBar
import com.meloder.app.ui.components.MeloderTab
import com.meloder.app.ui.downloads.DownloadsScreen
import com.meloder.app.ui.downloads.DownloadsViewModel
import com.meloder.app.ui.home.HomeEvent
import com.meloder.app.ui.home.HomeScreen
import com.meloder.app.ui.home.HomeViewModel
import com.meloder.app.ui.settings.SettingsScreen
import com.meloder.app.ui.settings.SettingsViewModel
import com.meloder.app.ui.theme.LocalReducedMotion
import com.meloder.app.ui.theme.MeloderColors
import com.meloder.app.ui.theme.MeloderText

@Composable
fun MeloderNavHost(
    container: AppContainer,
    incomingSharedText: String?,
    onSharedTextConsumed: () -> Unit,
    currentAppVersion: String,
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableStateOf(MeloderTab.HOME) }
    var notificationPrompted by remember { mutableStateOf(false) }
    val reducedMotion = LocalReducedMotion.current
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* Queue proceeds regardless of notification permission result. */ }

    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            extractorRegistry = container.extractorRegistry,
            downloadRepository = container.downloadRepository,
            settingsRepository = container.settingsRepository,
            cookieStore = container.cookieStore,
        ),
    )
    val downloadsViewModel: DownloadsViewModel = viewModel(
        factory = DownloadsViewModel.factory(
            downloadRepository = container.downloadRepository,
        ),
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            settingsRepository = container.settingsRepository,
            engineManager = container.engineManager,
            cookieStore = container.cookieStore,
            appUpdateChecker = container.appUpdateChecker,
            currentAppVersion = currentAppVersion,
        ),
    )

    val activeDownloadCount by container.downloadRepository
        .observeActiveCount()
        .collectAsStateWithLifecycle(initialValue = 0)

    LaunchedEffect(incomingSharedText) {
        val text = incomingSharedText?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        selectedTab = MeloderTab.HOME
        homeViewModel.onIncomingSharedText(text)
        onSharedTextConsumed()
    }

    LaunchedEffect(homeViewModel) {
        homeViewModel.events.collect { event ->
            if (event is HomeEvent.RequestNotificationPermission && !notificationPrompted) {
                notificationPrompted = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(MeloderColors.Canvas),
        containerColor = MeloderColors.Canvas,
        contentColor = MeloderColors.TextPrimary,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MeloderShellTopBar(
                title = if (selectedTab == MeloderTab.HOME) "Meloder" else selectedTab.label,
            )
        },
        bottomBar = {
            MeloderBottomBar(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it },
                activeDownloadCount = activeDownloadCount,
            )
        },
    ) { innerPadding ->
        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = if (reducedMotion) 0 else 150),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            label = "meloderNavCrossfade",
        ) { tab ->
            when (tab) {
                MeloderTab.HOME -> HomeScreen(
                    viewModel = homeViewModel,
                    onOpenDownloads = { selectedTab = MeloderTab.DOWNLOADS },
                    onOpenSettings = { selectedTab = MeloderTab.SETTINGS },
                )
                MeloderTab.DOWNLOADS -> DownloadsScreen(viewModel = downloadsViewModel)
                MeloderTab.SETTINGS -> SettingsScreen(viewModel = settingsViewModel)
            }
        }
    }
}

@Composable
private fun MeloderShellTopBar(title: String) {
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
