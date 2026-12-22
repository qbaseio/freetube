package io.qbase.freetube.player

import io.qbase.freetube.data.repository.SavedItem
import io.qbase.freetube.data.repository.SavedSession
import io.qbase.freetube.data.repository.resumePositionMs

/** The queue to put back into the player: [items] starting at [index], [positionMs] into it. */
data class RestorePlan<T>(val items: List<T>, val index: Int, val positionMs: Long)

/**
 * What to restore of a saved [session] (DESIGN.md §7.6). [toItem] returns null for an entry that can't be played any
 * more (a file outside the granted folders); it is dropped. If that is the current entry, the next one left takes its
 * place, from the start. The position follows the history's resume rule: a nearly finished video starts over.
 */
fun <T : Any> planRestore(session: SavedSession, toItem: (SavedItem) -> T?): RestorePlan<T>? {
    val items = session.items.map(toItem)
    val kept = items.filterNotNull()
    if (kept.isEmpty()) return null
    val current = session.state.index.coerceIn(items.indices)
    val index = items.take(current).count { it != null }.coerceAtMost(kept.lastIndex)
    val video = session.items[current].video
    val position = if (items[current] == null || video.isLive) null else resumePositionMs(session.state.positionMs, video.durationSec)
    return RestorePlan(kept, index, position ?: 0)
}
