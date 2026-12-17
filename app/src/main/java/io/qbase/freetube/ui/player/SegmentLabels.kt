package io.qbase.freetube.ui.player

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import io.qbase.freetube.R
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.core.model.SegmentCategory

@StringRes
fun SegmentCategory.labelRes(): Int = when (this) {
    SegmentCategory.SPONSOR -> R.string.segment_sponsor
    SegmentCategory.SELFPROMO -> R.string.segment_selfpromo
    SegmentCategory.INTERACTION -> R.string.segment_interaction
    SegmentCategory.INTRO -> R.string.segment_intro
    SegmentCategory.OUTRO -> R.string.segment_outro
    SegmentCategory.PREVIEW -> R.string.segment_preview
    SegmentCategory.MUSIC_OFFTOPIC -> R.string.segment_music_offtopic
    SegmentCategory.FILLER -> R.string.segment_filler
}

@StringRes
fun SegmentCategory.summaryRes(): Int = when (this) {
    SegmentCategory.SPONSOR -> R.string.segment_sponsor_summary
    SegmentCategory.SELFPROMO -> R.string.segment_selfpromo_summary
    SegmentCategory.INTERACTION -> R.string.segment_interaction_summary
    SegmentCategory.INTRO -> R.string.segment_intro_summary
    SegmentCategory.OUTRO -> R.string.segment_outro_summary
    SegmentCategory.PREVIEW -> R.string.segment_preview_summary
    SegmentCategory.MUSIC_OFFTOPIC -> R.string.segment_music_offtopic_summary
    SegmentCategory.FILLER -> R.string.segment_filler_summary
}

@Composable
fun SegmentAction.label(): String = stringResource(
    when (this) {
        SegmentAction.AUTO_SKIP -> R.string.segment_action_auto
        SegmentAction.SHOW_BUTTON -> R.string.segment_action_button
        SegmentAction.OFF -> R.string.segment_action_off
    },
)

/** Seek bar colors, close to SponsorBlock's own so they're recognizable. */
fun SegmentCategory.color(): Color = when (this) {
    SegmentCategory.SPONSOR -> Color(0xFF00D400)
    SegmentCategory.SELFPROMO -> Color(0xFFFFFF00)
    SegmentCategory.INTERACTION -> Color(0xFFCC00FF)
    SegmentCategory.INTRO -> Color(0xFF00FFFF)
    SegmentCategory.OUTRO -> Color(0xFF0202ED)
    SegmentCategory.PREVIEW -> Color(0xFF008FD6)
    SegmentCategory.MUSIC_OFFTOPIC -> Color(0xFFFF9900)
    SegmentCategory.FILLER -> Color(0xFF7300FF)
}
