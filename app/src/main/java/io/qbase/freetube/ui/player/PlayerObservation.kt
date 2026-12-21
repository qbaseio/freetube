package io.qbase.freetube.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue

/** Compose state mirror of the player properties the custom controls need. */
@Stable
class PlayerObservation(player: Player) {
    var playbackState by mutableIntStateOf(player.playbackState)
        private set
    var isPlaying by mutableStateOf(player.isPlaying)
        private set
    var error by mutableStateOf<PlaybackException?>(player.playerError)
        private set
    var mediaId by mutableStateOf(player.currentMediaItem?.mediaId)
        private set
    var tracks by mutableStateOf<Tracks>(player.currentTracks)
        private set
    var trackParameters by mutableStateOf<TrackSelectionParameters>(player.trackSelectionParameters)
        private set
    var videoHeight by mutableIntStateOf(player.videoSize.height)
        private set
    var videoWidth by mutableIntStateOf(player.videoSize.width)
        private set
    var playbackSpeed by mutableFloatStateOf(player.playbackParameters.speed)
        private set
    /** The captions to show now. */
    var cues by mutableStateOf<List<Cue>>(player.currentCuesOrEmpty())
        private set

    fun update(player: Player) {
        playbackState = player.playbackState
        isPlaying = player.isPlaying
        error = player.playerError
        mediaId = player.currentMediaItem?.mediaId
        tracks = player.currentTracks
        trackParameters = player.trackSelectionParameters
        videoHeight = player.videoSize.height
        videoWidth = player.videoSize.width
        playbackSpeed = player.playbackParameters.speed
        cues = player.currentCuesOrEmpty()
    }
}

private fun Player.currentCuesOrEmpty(): List<Cue> =
    if (isCommandAvailable(Player.COMMAND_GET_TEXT)) currentCues.cues else emptyList()

@Composable
fun rememberPlayerObservation(player: Player): PlayerObservation {
    val observation = remember(player) { PlayerObservation(player) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = observation.update(player)
        }
        player.addListener(listener)
        observation.update(player)
        onDispose { player.removeListener(listener) }
    }
    return observation
}
