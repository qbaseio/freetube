package io.qbase.freetube.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import io.qbase.freetube.R
import io.qbase.freetube.player.CaptionTrackRef
import io.qbase.freetube.player.SleepTimer
import io.qbase.freetube.ui.format.formatDuration
import kotlinx.coroutines.delay

private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

private enum class SettingsPage { Main, Quality, Speed, Captions, SleepTimer }

/**
 * The player's gear sheet: Quality, Playback speed, Captions and Sleep timer. Each row opens its choices in the
 * same sheet. [onSetSleepTimer] takes minutes, [SleepTimer.END_OF_VIDEO] or 0 (off); null leaves the sleep timer out.
 * The Captions row shows only when the item has [captions]; [onSelectCaption] gets the chosen track, null for Off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettingsSheet(
    player: Player,
    observation: PlayerObservation,
    sleepTimer: SleepTimer,
    onSetSleepTimer: ((Int) -> Unit)?,
    onDismiss: () -> Unit,
    captions: List<CaptionTrackRef> = emptyList(),
    selectedCaption: CaptionTrackRef? = null,
    onSelectCaption: (CaptionTrackRef?) -> Unit = {},
) {
    var page by remember { mutableStateOf(SettingsPage.Main) }
    val options = remember(observation.tracks) { observation.tracks.videoQualities() }
    val fixed = observation.trackParameters.fixedQuality(options)
    val autoLabel = stringResource(R.string.player_quality_auto)
    val qualityLabel = fixed?.label
        ?: (options.firstOrNull { it.height == observation.videoHeight }?.label
            ?: observation.videoHeight.takeIf { it > 0 }?.let { "${it}p" })
            ?.let { stringResource(R.string.player_quality_auto_current, it) }
        ?: autoLabel
    val normal = stringResource(R.string.player_speed_normal)
    fun speedLabel(speed: Float) = if (speed == 1f) normal else formatSpeed(speed)
    val sleepLabel = rememberSleepTimerLabel(sleepTimer) ?: stringResource(R.string.sleep_timer_off)
    val captionsOff = stringResource(R.string.captions_off)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            when (page) {
                SettingsPage.Main -> {
                    if (options.isNotEmpty()) {
                        MainRow(R.drawable.ic_tune, stringResource(R.string.player_quality), qualityLabel) {
                            page = SettingsPage.Quality
                        }
                    }
                    MainRow(R.drawable.ic_speed, stringResource(R.string.player_speed), speedLabel(observation.playbackSpeed)) {
                        page = SettingsPage.Speed
                    }
                    if (captions.isNotEmpty()) {
                        MainRow(
                            R.drawable.ic_closed_caption_off,
                            stringResource(R.string.player_captions),
                            selectedCaption?.let { captionLabel(it) } ?: captionsOff,
                        ) { page = SettingsPage.Captions }
                    }
                    if (onSetSleepTimer != null) {
                        MainRow(R.drawable.ic_bedtime, stringResource(R.string.sleep_timer), sleepLabel) {
                            page = SettingsPage.SleepTimer
                        }
                    }
                }
                SettingsPage.Quality -> {
                    BackRow(stringResource(R.string.player_quality)) { page = SettingsPage.Main }
                    ChoiceRow(autoLabel, selected = fixed == null) { player.selectQuality(null); onDismiss() }
                    options.forEach { option ->
                        ChoiceRow(option.label, selected = option == fixed) { player.selectQuality(option); onDismiss() }
                    }
                }
                SettingsPage.Speed -> {
                    BackRow(stringResource(R.string.player_speed)) { page = SettingsPage.Main }
                    PLAYBACK_SPEEDS.forEach { speed ->
                        ChoiceRow(speedLabel(speed), selected = speed == observation.playbackSpeed) {
                            player.setPlaybackSpeed(speed)
                            onDismiss()
                        }
                    }
                }
                SettingsPage.Captions -> {
                    BackRow(stringResource(R.string.player_captions)) { page = SettingsPage.Main }
                    ChoiceRow(captionsOff, selected = selectedCaption == null) { onSelectCaption(null); onDismiss() }
                    captions.forEach { track ->
                        ChoiceRow(captionLabel(track), selected = track == selectedCaption) {
                            onSelectCaption(track)
                            onDismiss()
                        }
                    }
                }
                SettingsPage.SleepTimer -> {
                    val onSet = onSetSleepTimer ?: return@Column
                    fun choose(minutes: Int) {
                        onSet(minutes)
                        onDismiss()
                    }
                    BackRow(stringResource(R.string.sleep_timer)) { page = SettingsPage.Main }
                    if (sleepTimer != SleepTimer.Off) {
                        ChoiceRow(stringResource(R.string.sleep_timer_off), selected = false) { choose(0) }
                    }
                    SLEEP_MINUTES.forEach { minutes ->
                        ChoiceRow(pluralStringResource(R.plurals.sleep_timer_minutes, minutes, minutes), selected = false) {
                            choose(minutes)
                        }
                    }
                    ChoiceRow(
                        stringResource(R.string.sleep_timer_end_of_video),
                        selected = sleepTimer == SleepTimer.EndOfVideo,
                    ) { choose(SleepTimer.END_OF_VIDEO) }
                }
            }
        }
    }
}

/** What a running sleep timer shows: the time left (ticking) or "End of video"; null while it is off. */
@Composable
fun rememberSleepTimerLabel(timer: SleepTimer): String? {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) {
        while (timer is SleepTimer.At) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    return when (timer) {
        SleepTimer.Off -> null
        is SleepTimer.At -> formatDuration(((timer.endsAtEpochMs - now).coerceAtLeast(0) + 999) / 1000)
        SleepTimer.EndOfVideo -> stringResource(R.string.sleep_timer_end_of_video)
    }
}

@Composable
private fun MainRow(icon: Int, label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BackRow(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onBack).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A fixed slot keeps the labels aligned whether or not they are checked.
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(24.dp))
        } else {
            Spacer(Modifier.width(24.dp))
        }
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
