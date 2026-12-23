package com.raouf.grabit.ui.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.downloader.VideoExtractor
import com.raouf.grabit.domain.model.SearchResult
import com.raouf.grabit.domain.model.SearchSite
import com.raouf.grabit.engine.errorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchState(
    val words: String,
    val site: SearchSite = SearchSite.YOUTUBE,
    val results: List<SearchResult>? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val complete: Boolean = false,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val extractor: VideoExtractor,
) : ViewModel() {

    private val _state = MutableStateFlow(SearchState(saved.get<String>("words").orEmpty()))
    val state = _state.asStateFlow()
    private var job: Job? = null
    private val earlier = mutableMapOf<Pair<String, SearchSite>, SearchState>()

    init { load(PAGE) }

    fun search(words: String) {
        if (words.isBlank()) return
        saved["words"] = words.trim()
        _state.update { SearchState(words.trim(), it.site) }
        load(PAGE)
    }

    fun setSite(site: SearchSite) {
        if (site == state.value.site) return
        val known = earlier[state.value.words to site]
        job?.cancel()
        _state.update { known ?: SearchState(it.words, site) }
        if (known == null) load(PAGE)
    }

    fun more() {
        val now = state.value
        if (now.loading || now.complete || now.error != null) return
        load((now.results?.size ?: 0) + PAGE)
    }

    fun retry() = load((state.value.results?.size ?: 0) + PAGE)

    private fun load(count: Int) {
        job?.cancel()
        val asked = state.value
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val results = extractor.search(asked.words, asked.site, count).distinctBy { it.url }
                val before = asked.results?.size ?: 0
                _state.update { it.copy(results = results, loading = false, complete = results.size <= before || count >= MAX) }
                earlier[asked.words to asked.site] = state.value
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = errorMessage(e)) }
            }
        }
    }

    private companion object {
        const val PAGE = 20
        const val MAX = 100
    }
}
