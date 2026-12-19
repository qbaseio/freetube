package io.qbase.freetube.ui.screen.settings

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.core.model.SegmentCategory
import io.qbase.freetube.core.model.SponsorBlockDefaults
import io.qbase.freetube.ui.player.label
import io.qbase.freetube.ui.player.labelRes
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.BuildConfig
import io.qbase.freetube.R
import io.qbase.freetube.core.logging.LogLevel
import io.qbase.freetube.data.prefs.AudioDownloadFormat
import io.qbase.freetube.data.prefs.BackgroundMode
import io.qbase.freetube.data.prefs.ThemeMode
import io.qbase.freetube.data.prefs.VideoCodec
import io.qbase.freetube.ui.components.FullScreenLoading
import io.qbase.freetube.ui.components.labelRes
import io.qbase.freetube.ui.download.audioLabel
import io.qbase.freetube.ui.download.rememberFreeTubeFolderGrant

private val QUALITIES = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val folderUsable by viewModel.folderUsable.collectAsStateWithLifecycle()
    val folderGrant = rememberFreeTubeFolderGrant(viewModel::onFolderPicked)
    val snackbar = remember { SnackbarHostState() }
    val folderFailed = stringResource(R.string.download_folder_failed)
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshFolder() // the grant may have been revoked meanwhile
        onPauseOrDispose {}
    }
    LaunchedEffect(viewModel) {
        viewModel.folderEvents.collect {
            when (it) {
                is SettingsViewModel.FolderEvent.NeedGrant -> folderGrant.request(it.folderExists)
                SettingsViewModel.FolderEvent.WrongFolder -> folderGrant.refused()
                SettingsViewModel.FolderEvent.Unusable -> snackbar.showSnackbar(folderFailed)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        val s = settings
        if (s == null) {
            Box(Modifier.padding(padding)) { FullScreenLoading() }
            return@Scaffold
        }
        val update = viewModel::update
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Section(R.string.settings_section_appearance) }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_theme),
                    options = ThemeMode.entries,
                    selected = s.theme,
                    label = { stringResource(it.label) },
                    onSelect = { v -> update { it.copy(theme = v) } },
                )
            }

            item { Section(R.string.settings_section_playback) }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_quality_wifi),
                    options = QUALITIES,
                    selected = s.defaultQualityWifi,
                    label = { "${it}p" },
                    onSelect = { v -> update { it.copy(defaultQualityWifi = v) } },
                )
            }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_quality_mobile),
                    options = QUALITIES,
                    selected = s.defaultQualityMobile,
                    label = { "${it}p" },
                    onSelect = { v -> update { it.copy(defaultQualityMobile = v) } },
                )
            }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_background_mode),
                    options = BackgroundMode.entries,
                    selected = s.backgroundMode,
                    label = { stringResource(it.label) },
                    description = { stringResource(it.description) },
                    onSelect = { v -> update { it.copy(backgroundMode = v) } },
                )
            }
            item {
                SwitchSetting(
                    title = stringResource(R.string.settings_keep_playing),
                    summary = stringResource(R.string.settings_keep_playing_summary),
                    checked = s.keepPlayingOnTaskRemoved,
                    onChange = { v -> update { it.copy(keepPlayingOnTaskRemoved = v) } },
                )
            }
            item {
                SwitchSetting(
                    title = stringResource(R.string.settings_autoplay),
                    summary = stringResource(R.string.settings_autoplay_summary),
                    checked = s.autoplayRelated,
                    onChange = { v -> update { it.copy(autoplayRelated = v) } },
                )
            }

            item { Section(R.string.settings_section_downloads) }
            item {
                // The folder is fixed (DESIGN.md §6.7): only access can be granted, when it's missing.
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_download_folder)) },
                    supportingContent = {
                        Text(stringResource(if (folderUsable) R.string.download_folder_path else R.string.download_folder_no_access))
                    },
                    trailingContent = if (folderUsable) {
                        null
                    } else {
                        { TextButton(onClick = viewModel::requestGrant) { Text(stringResource(R.string.download_folder_grant)) } }
                    },
                )
            }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_download_quality),
                    options = QUALITIES,
                    selected = s.downloadDefaultVideoHeight,
                    label = { "${it}p" },
                    onSelect = { v -> update { it.copy(downloadDefaultVideoHeight = v) } },
                )
            }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_download_codec),
                    options = VideoCodec.entries,
                    selected = s.downloadPreferredVideoCodec,
                    label = { it.label },
                    description = { stringResource(it.description) },
                    onSelect = { v -> update { it.copy(downloadPreferredVideoCodec = v) } },
                )
            }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_download_audio),
                    options = AudioDownloadFormat.entries,
                    selected = s.downloadDefaultAudioFormat,
                    label = { audioLabel(it) },
                    onSelect = { v -> update { it.copy(downloadDefaultAudioFormat = v) } },
                )
            }
            item {
                ChoiceSetting(
                    title = stringResource(R.string.settings_download_parallel),
                    options = (1..4).toList(),
                    selected = s.downloadMaxConcurrent,
                    label = { it.toString() },
                    onSelect = { v -> update { it.copy(downloadMaxConcurrent = v) } },
                )
            }
            item {
                SwitchSetting(
                    title = stringResource(R.string.settings_download_wifi_only),
                    summary = stringResource(R.string.settings_download_wifi_only_summary),
                    checked = s.downloadWifiOnly,
                    onChange = { v -> update { it.copy(downloadWifiOnly = v) } },
                )
            }
            item {
                SwitchSetting(
                    title = stringResource(R.string.settings_embed_thumbnail),
                    summary = stringResource(R.string.settings_embed_thumbnail_summary),
                    checked = s.downloadEmbedThumbnail,
                    onChange = { v -> update { it.copy(downloadEmbedThumbnail = v) } },
                )
            }
            item {
                SwitchSetting(
                    title = stringResource(R.string.settings_embed_metadata),
                    summary = stringResource(R.string.settings_embed_metadata_summary),
                    checked = s.downloadEmbedMetadata,
                    onChange = { v -> update { it.copy(downloadEmbedMetadata = v) } },
                )
            }

            item { Section(R.string.settings_section_sponsorblock) }
            item {
                SwitchSetting(
                    title = stringResource(R.string.settings_sponsorblock),
                    summary = stringResource(R.string.settings_sponsorblock_summary),
                    checked = s.sponsorBlockEnabled,
                    onChange = { v -> update { it.copy(sponsorBlockEnabled = v) } },
                )
            }
            if (s.sponsorBlockEnabled) {
                items(SegmentCategory.entries, key = { "sb-${it.name}" }) { category ->
                    ChoiceSetting(
                        title = stringResource(category.labelRes()),
                        options = SegmentAction.entries,
                        selected = s.sponsorBlockActions[category] ?: SegmentAction.OFF,
                        label = { it.label() },
                        onSelect = { v -> update { it.copy(sponsorBlockActions = it.sponsorBlockActions + (category to v)) } },
                    )
                }
                item {
                    ServerSetting(
                        server = s.sponsorBlockServer,
                        onChange = { v -> update { it.copy(sponsorBlockServer = v) } },
                    )
                }
            }

            item { Section(R.string.settings_section_diagnostics) }
            item {
                SwitchSetting(
                    title = stringResource(R.string.settings_logging),
                    summary = stringResource(R.string.settings_logging_summary),
                    checked = s.loggingEnabled,
                    onChange = { v -> update { it.copy(loggingEnabled = v) } },
                )
            }
            if (s.loggingEnabled) {
                item {
                    ChoiceSetting(
                        title = stringResource(R.string.settings_logging_level),
                        options = LogLevel.entries,
                        selected = s.loggingLevel,
                        label = { stringResource(it.labelRes) },
                        onSelect = { v -> update { it.copy(loggingLevel = v) } },
                        description = { stringResource(R.string.settings_logging_level_records, stringResource(it.labelRes)) },
                    )
                }
            }

            item { Section(R.string.settings_section_about) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_licenses)) },
                    supportingContent = { Text(stringResource(R.string.settings_licenses_summary)) },
                    modifier = Modifier.clickable(onClick = onOpenLicenses),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_version)) },
                    supportingContent = { Text(BuildConfig.VERSION_NAME) },
                )
            }
        }
    }
}

/** The SponsorBlock server, for self-hosted mirrors. Only https URLs are accepted. */
@Composable
private fun ServerSetting(server: String, onChange: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_sponsorblock_server)) },
        supportingContent = { Text(server) },
        modifier = Modifier.clickable { open = true },
    )
    if (!open) return
    var text by rememberSaveable { mutableStateOf(server) }
    val valid = text.trim().toHttpUrlOrNull()?.isHttps == true
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.settings_sponsorblock_server)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                isError = !valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onChange(text.trim().trimEnd('/'))
                open = false
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = { text = SponsorBlockDefaults.SERVER }) {
                Text(stringResource(R.string.settings_sponsorblock_server_reset))
            }
        },
    )
}

@Composable
private fun Section(title: Int) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchSetting(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.selectable(selected = checked, role = Role.Switch, onClick = { onChange(!checked) }),
    )
}

/** A setting with one value out of [options]: shows the current one, tap opens a radio list. */
@Composable
private fun <T> ChoiceSetting(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    description: (@Composable (T) -> String)? = null,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(listOfNotNull(label(selected), description?.invoke(selected)).joinToString(" · "))
        },
        modifier = Modifier.clickable { open = true },
    )
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(options) { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = option == selected, role = Role.RadioButton) {
                                onSelect(option)
                                open = false
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        androidx.compose.foundation.layout.Column(Modifier.padding(start = 12.dp)) {
                            Text(label(option))
                            description?.let {
                                Text(
                                    it(option),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private val ThemeMode.label
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }

private val BackgroundMode.label
    get() = when (this) {
        BackgroundMode.AUDIO_ONLY -> R.string.settings_background_audio
        BackgroundMode.KEEP_VIDEO -> R.string.settings_background_video
    }

private val BackgroundMode.description
    get() = when (this) {
        BackgroundMode.AUDIO_ONLY -> R.string.settings_background_audio_summary
        BackgroundMode.KEEP_VIDEO -> R.string.settings_background_video_summary
    }

private val VideoCodec.label
    get() = when (this) {
        VideoCodec.H264 -> "H.264"
        VideoCodec.VP9 -> "VP9"
        VideoCodec.AV1 -> "AV1"
    }

private val VideoCodec.description
    get() = when (this) {
        VideoCodec.H264 -> R.string.settings_codec_h264
        VideoCodec.VP9 -> R.string.settings_codec_vp9
        VideoCodec.AV1 -> R.string.settings_codec_av1
    }
