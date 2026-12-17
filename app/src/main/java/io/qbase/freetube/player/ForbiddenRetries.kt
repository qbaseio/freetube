package io.qbase.freetube.player

/**
 * When to re-resolve an item after an HTTP 403/410 (DESIGN.md §7.2). YouTube refuses stream URLs not only when
 * they expire: it also answers 403 now and then for URLs it handed out a minute earlier, and can do so again
 * later in the same video. So every 403 after the item has played gets fresh URLs, but refreshes that never
 * get playback going stop after [MAX_IN_A_ROW] and the error shows; giving up resets the count, so the
 * player's Retry tries again.
 */
class ForbiddenRetries {
    private val inARow = mutableMapOf<String, Int>()

    /** A 403 on [mediaId]: true to re-resolve it, false to let the error stand. */
    fun onForbidden(mediaId: String): Boolean {
        val count = inARow[mediaId] ?: 0
        if (count >= MAX_IN_A_ROW) {
            inARow.remove(mediaId)
            return false
        }
        inARow[mediaId] = count + 1
        return true
    }

    /** [mediaId] is playing: its URLs work, so a later 403 is a new incident. */
    fun onPlaying(mediaId: String) {
        inARow.remove(mediaId)
    }

    fun clear() = inARow.clear()

    companion object {
        const val MAX_IN_A_ROW = 2
    }
}
