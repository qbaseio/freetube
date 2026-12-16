package io.qbase.freetube.ui.player

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks

/** One selectable video quality of the current item. */
data class QualityOption(val height: Int, val fps: Int, internal val group: Tracks.Group, internal val trackIndex: Int) {
    val label: String get() = if (fps > 30) "${height}p$fps" else "${height}p"
}

/** Supported video qualities, best first; one entry per height and frame rate. */
fun Tracks.videoQualities(): List<QualityOption> =
    groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        .flatMap { group ->
            (0 until group.length)
                .filter { group.isTrackSupported(it) }
                .map { QualityOption(group.getTrackFormat(it).height, group.getTrackFormat(it).frameRate.toInt(), group, it) }
        }
        .filter { it.height > 0 }
        .distinctBy { it.height to it.fps }
        .sortedWith(compareByDescending<QualityOption> { it.height }.thenByDescending { it.fps })

/** The quality fixed by the user, or null for Auto. */
fun TrackSelectionParameters.fixedQuality(options: List<QualityOption>): QualityOption? {
    val override = overrides.values.firstOrNull { it.type == C.TRACK_TYPE_VIDEO } ?: return null
    return options.firstOrNull { it.group.mediaTrackGroup == override.mediaTrackGroup && it.trackIndex in override.trackIndices }
}

/** Fixes the video quality to [option], or returns to Auto (adaptive) when it is null. */
fun Player.selectQuality(option: QualityOption?) {
    val builder = trackSelectionParameters.buildUpon()
    if (option == null) {
        builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
    } else {
        builder.setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex))
    }
    trackSelectionParameters = builder.build()
}
