package io.qbase.freetube.download

/**
 * The downloads waiting for a slot and the number running, in this process (DESIGN.md §6.5).
 * Download ids grow with enqueue order, so a playlist batch is in its YouTube order.
 */
data class SlotState(val waiting: Set<Long> = emptySet(), val active: Int = 0)

/**
 * The waiting downloads that may start now: the lowest ids, as many as free slots under [max]. JobScheduler starts
 * jobs in any order; handing slots out by id keeps downloads starting in the order they were queued.
 */
fun nextToRun(state: SlotState, max: Int): Set<Long> {
    val free = (max.coerceAtLeast(1) - state.active).coerceAtLeast(0)
    return state.waiting.sorted().take(free).toSet()
}
