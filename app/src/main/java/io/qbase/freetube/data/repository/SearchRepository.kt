package io.qbase.freetube.data.repository

import androidx.paging.PagingData
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.SearchFilter
import io.qbase.freetube.data.db.SearchHistoryDao
import io.qbase.freetube.data.db.SearchHistoryEntity
import io.qbase.freetube.data.extractor.YoutubeExtractor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchRepository @Inject constructor(
    private val extractor: YoutubeExtractor,
    private val historyDao: SearchHistoryDao,
) {
    fun search(query: String, filter: SearchFilter): Flow<PagingData<ListItem>> =
        pager { extractor.search(query, filter, it) }

    suspend fun suggestions(query: String): Outcome<List<String>> = outcomeOf { extractor.searchSuggestions(query) }

    /** Most recent first. */
    fun history(limit: Int = 50): Flow<List<String>> = historyDao.observeRecent(limit).map { list -> list.map { it.query } }

    suspend fun addToHistory(query: String) {
        historyDao.upsert(SearchHistoryEntity(query.trim(), System.currentTimeMillis()))
    }

    suspend fun removeFromHistory(query: String) = historyDao.delete(query)
}
