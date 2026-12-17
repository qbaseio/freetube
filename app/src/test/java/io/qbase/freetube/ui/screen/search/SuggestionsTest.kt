package io.qbase.freetube.ui.screen.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionsTest {
    private val history = listOf("kotlin flow", "android", "Kotlin coroutines", "jetpack compose")

    @Test fun `blank query lists recent history only`() {
        val result = mergeSuggestions("", history, remote = listOf("ignored"), maxHistory = 3)
        assertEquals(listOf("kotlin flow", "android", "Kotlin coroutines"), result.map { it.text })
        assertEquals(true, result.all { it.fromHistory })
    }

    @Test fun `history matching prefix first, then remote without duplicates`() {
        val result = mergeSuggestions("kot", history, remote = listOf("kotlin coroutines", "kotlin tutorial"))
        assertEquals(
            listOf(
                Suggestion("kotlin flow", true),
                Suggestion("Kotlin coroutines", true),
                Suggestion("kotlin tutorial", false),
            ),
            result,
        )
    }

    @Test fun `total is capped`() {
        val remote = (1..30).map { "q $it" }
        assertEquals(15, mergeSuggestions("q", emptyList(), remote).size)
    }

    @Test fun `query is trimmed`() {
        assertEquals("android", mergeSuggestions("  andr ", history, emptyList()).single().text)
    }
}
