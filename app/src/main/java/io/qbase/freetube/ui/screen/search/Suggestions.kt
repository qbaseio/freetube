package io.qbase.freetube.ui.screen.search

data class Suggestion(val text: String, val fromHistory: Boolean)

/**
 * Search history entries matching [query] (all of them when it is blank) come first, most recent first,
 * then YouTube's suggestions that are not already listed. Matching ignores case.
 */
fun mergeSuggestions(
    query: String,
    history: List<String>,
    remote: List<String>,
    maxHistory: Int = 8,
    maxTotal: Int = 15,
): List<Suggestion> {
    val q = query.trim()
    val fromHistory = history
        .filter { q.isEmpty() || it.startsWith(q, ignoreCase = true) }
        .take(maxHistory)
    val listed = fromHistory.mapTo(HashSet()) { it.lowercase() }
    val fromRemote = if (q.isEmpty()) emptyList() else remote.filter { listed.add(it.lowercase()) }
    return (fromHistory.map { Suggestion(it, fromHistory = true) } + fromRemote.map { Suggestion(it, fromHistory = false) })
        .take(maxTotal)
}
