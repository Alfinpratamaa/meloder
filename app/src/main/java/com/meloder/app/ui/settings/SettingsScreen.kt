package com.meloder.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meloder.app.domain.model.CookieInfo
import com.meloder.app.domain.model.CookieScope
import com.meloder.app.domain.model.DefaultGifBehavior
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.EngineUpdateChannel
import com.meloder.app.domain.model.Platform
import com.meloder.app.ui.components.MeloderFilterChipRow
import com.meloder.app.ui.components.MeloderPrimaryPill
import com.meloder.app.ui.components.MeloderSecondaryPill
import com.meloder.app.ui.theme.MeloderColors
import com.meloder.app.ui.theme.MeloderText

private val SectionShape = RoundedCornerShape(16.dp)
private const val MaxCookieBytes = 2 * 1024 * 1024

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingCookieScope by remember { mutableStateOf<CookieScope?>(null) }

    val cookieDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        val scope = pendingCookieScope
        pendingCookieScope = null
        if (uri == null || scope == null) return@rememberLauncherForActivityResult

        val contentResult = readTextWithLimit(context, uri, MaxCookieBytes)
        contentResult.fold(
            onSuccess = { text -> viewModel.importCookies(scope, text) },
            onFailure = { error ->
                viewModel.reportCookieImportError(
                    error.message ?: "Unable to read the selected cookies file.",
                )
            },
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MeloderColors.Canvas),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Defaults
        item(key = "section_defaults", contentType = "settings_section") {
            SettingsSection(title = "Defaults") {
                SettingChipGroup(
                    label = "Default video quality",
                    items = DownloadPreset.videoPresets,
                    selected = uiState.settings.defaultVideoPreset,
                    itemLabel = { it.label },
                    onSelect = viewModel::setDefaultVideoPreset,
                )
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                SettingChipGroup(
                    label = "Default audio format",
                    items = DownloadPreset.audioPresets,
                    selected = uiState.settings.defaultAudioPreset,
                    itemLabel = { it.label },
                    onSelect = viewModel::setDefaultAudioPreset,
                )
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                SettingChipGroup(
                    label = "Default GIF behavior",
                    items = DefaultGifBehavior.entries,
                    selected = uiState.settings.defaultGifBehavior,
                    itemLabel = { it.displayName },
                    onSelect = viewModel::setDefaultGifBehavior,
                )
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                SettingChipGroup(
                    label = "Max concurrent downloads",
                    items = listOf(1, 2, 3),
                    selected = uiState.settings.maxConcurrentDownloads,
                    itemLabel = { "$it" },
                    onSelect = viewModel::setMaxConcurrentDownloads,
                )
            }
        }

        // Extraction Engine
        item(key = "section_engine", contentType = "settings_section") {
            SettingsSection(title = "Extraction Engine") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "yt-dlp version",
                        style = MeloderText.PostBody,
                        color = MeloderColors.TextPrimary,
                    )
                    Text(
                        text = uiState.settings.engineVersion ?: "Bundled",
                        style = MeloderText.QuotedBody,
                        color = MeloderColors.TextSecondary,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                SettingChipGroup(
                    label = "Update channel",
                    items = EngineUpdateChannel.entries,
                    selected = uiState.settings.engineUpdateChannel,
                    itemLabel = { it.displayName },
                    onSelect = viewModel::setEngineUpdateChannel,
                )
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MeloderPrimaryPill(
                        text = "Update Engine",
                        onClick = viewModel::updateEngine,
                        isLoading = uiState.isUpdatingEngine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    uiState.engineUpdateMessage?.let { message ->
                        Text(
                            text = message,
                            style = MeloderText.Caption,
                            color = if (uiState.engineUpdateIsError) {
                                MeloderColors.ErrorRed
                            } else {
                                MeloderColors.TextSecondary
                            },
                        )
                    }
                    Text(
                        text = "Updates are manual only to avoid GitHub API rate limits on shared networks.",
                        style = MeloderText.Caption,
                        color = MeloderColors.TextSecondary,
                    )
                }
            }
        }

        // Cookies (cookies.txt)
        item(key = "section_cookies", contentType = "settings_section") {
            SettingsSection(title = "Cookies (cookies.txt)") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Stored privately on-device, excluded from backups, and never logged. Use only for content you are authorized to access. Consider a secondary account to reduce account-checkpoint risk.",
                        style = MeloderText.Caption,
                        color = MeloderColors.TextSecondary,
                    )
                    uiState.cookieMessage?.let { message ->
                        Text(
                            text = message,
                            style = MeloderText.Caption,
                            color = if (uiState.cookieIsError) {
                                MeloderColors.ErrorRed
                            } else {
                                MeloderColors.SuccessGreen
                            },
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)

                CookieScopeRow(
                    title = "Shared cookies.txt",
                    helper = "Fallback file for supported platforms without a dedicated file.",
                    info = uiState.cookieInfoFor(CookieScope.Shared),
                    enabled = uiState.settings.sharedCookiesEnabled,
                    onToggle = viewModel::setSharedCookiesEnabled,
                    onImport = {
                        pendingCookieScope = CookieScope.Shared
                        cookieDocumentPicker.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                    },
                    onClear = { viewModel.clearCookies(CookieScope.Shared) },
                )

                Platform.entries.filter { it.supportsCookies }.forEach { platform ->
                    HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                    val scope = CookieScope.PlatformSpecific(platform)
                    CookieScopeRow(
                        title = platform.displayName,
                        helper = when (platform) {
                            Platform.X -> "Use x.com cookies (not twitter.com)."
                            Platform.INSTAGRAM -> "Needed for Stories and some login-gated posts."
                            Platform.YOUTUBE -> "Helps with age-gated or members-only access."
                            Platform.TIKTOK -> "Optional fallback for region/login prompts."
                            Platform.THREADS -> null
                        },
                        info = uiState.cookieInfoFor(scope),
                        enabled = platform in uiState.settings.enabledCookiePlatforms,
                        onToggle = { enabled -> viewModel.setPlatformCookiesEnabled(platform, enabled) },
                        onImport = {
                            pendingCookieScope = scope
                            cookieDocumentPicker.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                        },
                        onClear = { viewModel.clearCookies(scope) },
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                Text(
                    text = "Threads: public posts only (cookies are not supported).",
                    style = MeloderText.Caption,
                    color = MeloderColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        // Storage & About
        item(key = "section_about", contentType = "settings_section") {
            SettingsSection(title = "Storage & About") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Saved media folders",
                        style = MeloderText.PostBody,
                        color = MeloderColors.TextPrimary,
                    )
                    Text(
                        text = "Video: Movies/Meloder/<Platform>\nImage & GIF: Pictures/Meloder/<Platform>\nAudio: Music/Meloder/<Platform>",
                        style = MeloderText.Caption,
                        color = MeloderColors.TextSecondary,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "App version",
                        style = MeloderText.PostBody,
                        color = MeloderColors.TextPrimary,
                    )
                    Text(
                        text = uiState.currentAppVersion,
                        style = MeloderText.QuotedBody,
                        color = MeloderColors.TextSecondary,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MeloderSecondaryPill(
                            text = if (uiState.isCheckingAppUpdate) "Checking..." else "Check App Updates",
                            onClick = viewModel::checkForAppUpdate,
                            enabled = !uiState.isCheckingAppUpdate,
                        )
                        val info = uiState.appUpdateInfo
                        if (info != null && info.isUpdateAvailable) {
                            MeloderPrimaryPill(
                                text = "Open Release",
                                onClick = { openUrl(context, info.releaseUrl) },
                            )
                        }
                    }
                    uiState.appUpdateMessage?.let { message ->
                        Text(
                            text = message,
                            style = MeloderText.Caption,
                            color = if (uiState.appUpdateIsError) {
                                MeloderColors.ErrorRed
                            } else {
                                MeloderColors.TextSecondary
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MeloderText.SectionHeader,
            color = MeloderColors.TextSecondaryOnCanvas,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SectionShape)
                .background(MeloderColors.Surface1)
                .border(1.dp, MeloderColors.Divider, SectionShape),
            content = content,
        )
    }
}

@Composable
private fun <T> SettingChipGroup(
    label: String,
    items: List<T>,
    selected: T,
    itemLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MeloderText.PostBody,
            color = MeloderColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        MeloderFilterChipRow(
            items = items,
            selected = selected,
            label = itemLabel,
            onSelect = onSelect,
            contentPadding = PaddingValues(horizontal = 16.dp),
        )
    }
}

@Composable
private fun CookieScopeRow(
    title: String,
    helper: String?,
    info: CookieInfo,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onImport: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MeloderText.PostBody,
                    color = MeloderColors.TextPrimary,
                )
                val summary = if (info.exists) {
                    val domainPreview = info.domains.take(2).joinToString(", ")
                    if (domainPreview.isNotEmpty()) {
                        "${info.cookieCount} cookies · $domainPreview"
                    } else {
                        "${info.cookieCount} cookies imported"
                    }
                } else {
                    "Not imported"
                }
                Text(
                    text = summary,
                    style = MeloderText.Caption,
                    color = MeloderColors.TextSecondary,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                enabled = info.exists || enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MeloderColors.Canvas,
                    checkedTrackColor = MeloderColors.TextPrimary,
                    checkedBorderColor = MeloderColors.TextPrimary,
                    uncheckedThumbColor = MeloderColors.TextSecondary,
                    uncheckedTrackColor = MeloderColors.Surface2,
                    uncheckedBorderColor = MeloderColors.ThreadLine,
                    disabledCheckedThumbColor = MeloderColors.Canvas,
                    disabledCheckedTrackColor = MeloderColors.TextSecondary,
                    disabledUncheckedThumbColor = MeloderColors.TextTertiary,
                    disabledUncheckedTrackColor = MeloderColors.Surface1,
                    disabledUncheckedBorderColor = MeloderColors.Divider,
                ),
            )
        }

        if (!helper.isNullOrBlank()) {
            Text(
                text = helper,
                style = MeloderText.Caption,
                color = MeloderColors.TextSecondary,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MeloderSecondaryPill(
                text = if (info.exists) "Replace" else "Import",
                onClick = onImport,
            )
            if (info.exists) {
                MeloderSecondaryPill(
                    text = "Clear",
                    onClick = onClear,
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}

private fun readTextWithLimit(
    context: Context,
    uri: Uri,
    maxBytes: Int,
): Result<String> = runCatching {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("Unable to open selected file.")
    input.use { stream ->
        val buffer = ByteArray(8192)
        val output = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                error("Cookies file is too large (max 2 MB).")
            }
            output.write(buffer, 0, read)
        }
        output.toString(Charsets.UTF_8.name())
    }
}

private fun openUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser app found to open link.", Toast.LENGTH_SHORT).show()
    }
}
