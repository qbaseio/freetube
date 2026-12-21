package io.qbase.freetube.ui.screen.playlist

import io.qbase.freetube.core.model.VideoSummary

/**
 * The episodes selected on a playlist page for a batch download (DESIGN.md §6.2). Empty means not selecting.
 * [anchor] is the row long-pressed last: the next long-press selects everything between the two.
 */
data class PlaylistSelection(val ids: Set<String> = emptySet(), val anchor: String? = null) {
    val active: Boolean get() = ids.isNotEmpty()

    /** A tap while selecting: adds or removes [id]. Removing the last one ends the selection. */
    fun toggle(id: String): PlaylistSelection {
        val next = if (id in ids) ids - id else ids + id
        return if (next.isEmpty()) PlaylistSelection() else copy(ids = next)
    }

    /**
     * A long-press on [target]: starts selecting with it, or, while selecting, adds every row of [order] (the loaded
     * list's video ids, top to bottom) from the anchor to [target], both included, in either direction.
     */
    fun longPress(order: List<String>, target: String): PlaylistSelection {
        val from = anchor?.let(order::indexOf) ?: -1
        val to = order.indexOf(target)
        if (!active || from < 0 || to < 0) return PlaylistSelection(ids + target, target)
        val range = order.subList(minOf(from, to), maxOf(from, to) + 1)
        return PlaylistSelection(ids + range, target)
    }

    /** The selected videos of [loaded], in playlist order whatever order they were picked in. */
    fun inOrder(loaded: List<VideoSummary>): List<VideoSummary> =
        loaded.filter { it.id in ids }.distinctBy { it.id }
}
