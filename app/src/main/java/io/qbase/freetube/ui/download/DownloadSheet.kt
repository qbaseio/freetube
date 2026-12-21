package io.qbase.freetube.ui.download

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import io.qbase.freetube.download.storage.DownloadFileNames
import io.qbase.freetube.ui.library.PlaylistNameDialog
import io.qbase.freetube.R
import io.qbase.freetube.data.prefs.AudioDownloadFormat
import io.qbase.freetube.download.AudioDownloadOption
import io.qbase.freetube.download.VideoDownloadOption
import io.qbase.freetube.download.withCaption
import io.qbase.freetube.ui.player.captionLanguageName
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.player.VideoCodecFamily

/** The sheet's **Save to** row (DESIGN.md §6.8): the playlists to offer and the one chosen (null: none yet). */
data class SaveTarget(
    val playlists: List<String> = emptyList(),
    val selected: String? = null,
    val alreadyThere: Boolean = false,
    /** For a playlist batch: how many of its videos the chosen playlist already has, or will get, and are skipped. */
    val skipCount: Int = 0,
)

/**
 * The bottom sheet behind the Download button (DESIGN.md §6.2): the playlist to save into, then a Video tab and an
 * Audio tab. Every download goes into a playlist, so the options are disabled until one is chosen (§6.8).
 * The Video tab also picks one of [captions] to embed (§16.4); [onVideo] gets the option with it in its spec.
 * While the options load (opened from a ⋮ menu), [placeholder] shows in place of the tabs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(
    videoOptions: List<VideoDownloadOption>,
    audioOptions: List<AudioDownloadOption>,
    onVideo: (VideoDownloadOption) -> Unit,
    onAudio: (AudioDownloadOption) -> Unit,
    onDismiss: () -> Unit,
    /** Chosen by the download defaults in Settings: listed first and labelled. */
    defaultVideo: VideoDownloadOption? = null,
    defaultAudio: AudioDownloadOption? = null,
    saveTo: SaveTarget = SaveTarget(),
    onSaveTo: (String) -> Unit = {},
    captions: List<CaptionTrack> = emptyList(),
    caption: CaptionTrack? = null,
    onCaption: (CaptionTrack?) -> Unit = {},
    placeholder: (@Composable () -> Unit)? = null,
    /** Replaces "Download" (a playlist batch: "Download N episodes"). */
    title: String? = null,
    /** A line under the Save to row; with [blocked], the options are disabled (more than the job limit, §6.5). */
    note: String? = null,
    blocked: Boolean = false,
    /** A playlist batch: heights read "Up to 1080p", each video taking its best at or below it. */
    batch: Boolean = false,
) {
    // Picked again once the options arrive.
    var tab by rememberSaveable(placeholder == null) { mutableIntStateOf(if (videoOptions.isEmpty()) 1 else 0) }
    val context = LocalContext.current
    val resources = LocalResources.current
    fun size(bytes: Long?) = bytes?.let { resources.getString(R.string.download_size_estimate, Formatter.formatShortFileSize(context, it)) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                title ?: stringResource(R.string.download_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            SaveToRow(saveTo, onSaveTo)
            note?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (blocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (placeholder != null) {
                placeholder()
                return@Column
            }
            SecondaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.download_tab_video)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.download_tab_audio)) })
            }
            val empty = stringResource(R.string.download_no_options)
            val originalNote = stringResource(R.string.download_audio_original_note)
            val convertNote = stringResource(R.string.download_audio_upsample_note)
            val defaultLabel = stringResource(R.string.download_default_choice)
            val canDownload = saveTo.selected != null && !blocked
            // Options look disabled until a playlist is chosen.
            val itemColors = if (canDownload) {
                ListItemDefaults.colors()
            } else {
                val faded = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                ListItemDefaults.colors(headlineColor = faded, supportingColor = faded, overlineColor = faded)
            }
            val videoList = listOfNotNull(defaultVideo) + videoOptions.filter { it != defaultVideo }
            val audioList = listOfNotNull(defaultAudio) + audioOptions.filter { it != defaultAudio }
            LazyColumn(Modifier.fillMaxWidth()) {
                if (tab == 0) {
                    if (videoOptions.isEmpty()) item { Text(empty, Modifier.padding(16.dp)) }
                    if (videoOptions.isNotEmpty() && captions.isNotEmpty()) {
                        item(key = "captions") { CaptionRow(captions, caption, onCaption) }
                    }
                    items(videoList, key = { "${it.spec.height}-${it.spec.fps}-${it.spec.codec}" }) { option ->
                        val spec = option.spec
                        ListItem(
                            overlineContent = if (option == defaultVideo) ({ Text(defaultLabel) }) else null,
                            headlineContent = {
                                Text(
                                    if (batch) {
                                        stringResource(R.string.download_batch_up_to, qualityLabel(spec.height, 30))
                                    } else {
                                        qualityLabel(spec.height, spec.fps)
                                    },
                                )
                            },
                            supportingContent = { Text(listOfNotNull(codecLabel(spec.codec), size(option.estimatedBytes)).joinToString(" · ")) },
                            modifier = Modifier.clickable(enabled = canDownload) {
                                onVideo(option.copy(spec = option.spec.withCaption(caption)))
                            },
                            colors = itemColors,
                        )
                    }
                } else {
                    if (audioOptions.isEmpty()) item { Text(empty, Modifier.padding(16.dp)) }
                    items(audioList, key = { it.spec.format.name }) { option ->
                        val format = option.spec.format
                        val original = format == AudioDownloadFormat.M4A_ORIGINAL || format == AudioDownloadFormat.OPUS_ORIGINAL
                        ListItem(
                            overlineContent = if (option == defaultAudio) ({ Text(defaultLabel) }) else null,
                            headlineContent = { Text(audioLabel(format)) },
                            supportingContent = {
                                Text(listOfNotNull(if (original) originalNote else convertNote, size(option.estimatedBytes)).joinToString(" · "))
                            },
                            modifier = Modifier.clickable(enabled = canDownload) { onAudio(option) },
                            colors = itemColors,
                        )
                    }
                }
            }
        }
    }
}

/** The caption track to embed in a video download: None, or one of the video's tracks. */
@Composable
private fun CaptionRow(captions: List<CaptionTrack>, selected: CaptionTrack?, onSelect: (CaptionTrack?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    @Composable
    fun label(track: CaptionTrack?): String {
        track ?: return stringResource(R.string.download_captions_none)
        val name = captionLanguageName(track.languageTag, track.name) ?: track.languageTag
        return if (track.isAutoGenerated) stringResource(R.string.captions_auto_generated, name) else name
    }
    val sorted = remember(captions) {
        captions.sortedWith(
            compareBy<CaptionTrack, String>(String.CASE_INSENSITIVE_ORDER) { captionLanguageName(it.languageTag, it.name).orEmpty() }
                .thenBy { it.isAutoGenerated },
        )
    }
    Box {
        ListItem(
            headlineContent = { Text(label(selected)) },
            overlineContent = { Text(stringResource(R.string.download_captions)) },
            leadingContent = { Icon(painterResource(R.drawable.ic_closed_caption_off), contentDescription = null) },
            trailingContent = { Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null) },
            modifier = Modifier.clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf(null) + sorted).forEach { track ->
                DropdownMenuItem(
                    text = { Text(label(track)) },
                    trailingIcon = if (track == selected) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
                    onClick = { open = false; onSelect(track) },
                )
            }
        }
    }
}

@Composable
private fun SaveToRow(target: SaveTarget, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = {
                Text(
                    target.selected ?: stringResource(R.string.download_playlist_required),
                    color = if (target.selected == null) MaterialTheme.colorScheme.primary else Color.Unspecified,
                )
            },
            overlineContent = { Text(stringResource(R.string.download_save_to)) },
            supportingContent = when {
                target.alreadyThere -> {
                    { Text(stringResource(R.string.download_playlist_already), color = MaterialTheme.colorScheme.error) }
                }
                target.skipCount > 0 -> {
                    {
                        Text(
                            pluralStringResource(R.plurals.download_batch_skipped, target.skipCount, target.skipCount),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                else -> null
            },
            leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
            trailingContent = { Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null) },
            // With no playlists yet, there is nothing to pick: name a new one right away.
            modifier = Modifier.clickable { if (target.playlists.isEmpty()) naming = true else open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            target.playlists.forEach { name ->
                DropdownMenuItem(
                    text = { Text(name) },
                    trailingIcon = if (name == target.selected) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
                    onClick = { open = false; onSelect(name) },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.download_playlist_new)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_add), null) },
                onClick = { open = false; naming = true },
            )
        }
    }
    if (naming) {
        PlaylistNameDialog(
            title = stringResource(R.string.action_new_playlist),
            confirm = stringResource(R.string.action_create),
            onConfirm = { typed ->
                naming = false
                // The folder is made when the first download into it finishes (DESIGN.md §6.8).
                DownloadFileNames.folderName(typed)?.let { name ->
                    onSelect(target.playlists.firstOrNull { it.equals(name, ignoreCase = true) } ?: name)
                }
            },
            onDismiss = { naming = false },
        )
    }
}

fun qualityLabel(height: Int, fps: Int) = if (fps > 30) "${height}p$fps" else "${height}p"

fun codecLabel(codec: VideoCodecFamily) = when (codec) {
    VideoCodecFamily.H264 -> "H.264"
    VideoCodecFamily.VP9 -> "VP9"
    VideoCodecFamily.AV1 -> "AV1"
}

@Composable
fun audioLabel(format: AudioDownloadFormat): String = when (format) {
    AudioDownloadFormat.M4A_ORIGINAL -> stringResource(R.string.download_audio_original, "M4A")
    AudioDownloadFormat.OPUS_ORIGINAL -> stringResource(R.string.download_audio_original, "Opus")
    else -> {
        // Names look like MP3_192: codec, then kbps.
        val (codec, kbps) = format.name.split('_')
        val name = when (codec) {
            "MP3" -> "MP3"
            "AAC" -> "AAC"
            else -> "Opus"
        }
        stringResource(R.string.download_audio_converted, name, kbps.toInt())
    }
}
