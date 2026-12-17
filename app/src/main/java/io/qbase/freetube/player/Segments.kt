package io.qbase.freetube.player

import android.os.Bundle
import androidx.media3.session.SessionCommand
import io.qbase.freetube.core.model.PlannedSegment
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.core.model.SegmentCategory
import io.qbase.freetube.core.model.SkipSegment

/** An auto-skip that just happened, for the "Skipped sponsor · Undo" message. [seq] tells repeats apart. */
data class SkipEvent(val category: SegmentCategory, val fromMs: Long, val atEpochMs: Long, val seq: Int)

/**
 * SponsorBlock state that [PlaybackService] publishes in its session extras (DESIGN.md §14.2): the current
 * item's planned segments (for the seek bar and skip buttons) and the last auto-skip.
 */
object SegmentExtras {
    const val ACTION_UNDO_SKIP = "io.qbase.freetube.UNDO_SKIP"
    val UNDO_SKIP = SessionCommand(ACTION_UNDO_SKIP, Bundle.EMPTY)

    private const val ITEM = "sbItem"
    private const val STARTS = "sbStarts"
    private const val ENDS = "sbEnds"
    private const val CATEGORIES = "sbCategories"
    private const val ACTIONS = "sbActions"
    private const val SKIP_CATEGORY = "sbSkipCategory"
    private const val SKIP_FROM = "sbSkipFrom"
    private const val SKIP_AT = "sbSkipAt"
    private const val SKIP_SEQ = "sbSkipSeq"

    fun put(extras: Bundle, mediaId: String?, segments: List<PlannedSegment>, lastSkip: SkipEvent?) {
        extras.putString(ITEM, mediaId)
        extras.putLongArray(STARTS, segments.map { it.segment.startMs }.toLongArray())
        extras.putLongArray(ENDS, segments.map { it.segment.endMs }.toLongArray())
        extras.putIntArray(CATEGORIES, segments.map { it.segment.category.ordinal }.toIntArray())
        extras.putIntArray(ACTIONS, segments.map { it.action.ordinal }.toIntArray())
        lastSkip?.let {
            extras.putInt(SKIP_CATEGORY, it.category.ordinal)
            extras.putLong(SKIP_FROM, it.fromMs)
            extras.putLong(SKIP_AT, it.atEpochMs)
            extras.putInt(SKIP_SEQ, it.seq)
        }
    }

    /** The segments and the item they belong to (segments of another item must not show on this one). */
    fun segments(extras: Bundle): Pair<String?, List<PlannedSegment>> {
        val starts = extras.getLongArray(STARTS) ?: return null to emptyList()
        val ends = extras.getLongArray(ENDS) ?: return null to emptyList()
        val categories = extras.getIntArray(CATEGORIES) ?: return null to emptyList()
        val actions = extras.getIntArray(ACTIONS) ?: return null to emptyList()
        val list = starts.indices.mapNotNull { i ->
            val category = SegmentCategory.entries.getOrNull(categories.getOrNull(i) ?: -1) ?: return@mapNotNull null
            val action = SegmentAction.entries.getOrNull(actions.getOrNull(i) ?: -1) ?: return@mapNotNull null
            PlannedSegment(SkipSegment(starts[i], ends.getOrElse(i) { starts[i] }, category), action)
        }
        return extras.getString(ITEM) to list
    }

    fun lastSkip(extras: Bundle): SkipEvent? {
        if (!extras.containsKey(SKIP_SEQ)) return null
        val category = SegmentCategory.entries.getOrNull(extras.getInt(SKIP_CATEGORY)) ?: return null
        return SkipEvent(category, extras.getLong(SKIP_FROM), extras.getLong(SKIP_AT), extras.getInt(SKIP_SEQ))
    }
}
