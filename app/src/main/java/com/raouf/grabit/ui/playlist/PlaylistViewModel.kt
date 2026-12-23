package com.raouf.grabit.ui.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.data.downloader.VideoExtractor
import com.raouf.grabit.domain.model.PlaylistInfo
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.model.NewDownload
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlaylistState(
    val isLoading: Boolean = true,
    val info: PlaylistInfo? = null,
    val error: String? = null,
    val selectedIds: Set<Int> = emptySet(), // indices
    val downloadStarted: Boolean = false,
)

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val extractor: VideoExtractor,
    private val repository: DownloadRepository,
) : ViewModel() {

    // Already decoded by the navigation library.
    private val url: String = savedStateHandle.get<String>("url").orEmpty()
    private var submitted = false

    private val _state = MutableStateFlow(PlaylistState())
    val state = _state.asStateFlow()

    init {
        extractPlaylist()
    }

    private fun extractPlaylist() {
        viewModelScope.launch {
            _state.value = PlaylistState(isLoading = true)
            try {
                val info = extractor.extractPlaylist(url)
                _state.value = PlaylistState(
                    isLoading = false,
                    info = info,
                    selectedIds = info.entries.indices.toSet(), // all selected by default
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = PlaylistState(
                    isLoading = false,
                    error = errorMessage(e),
                )
            }
        }
    }

    fun toggleEntry(index: Int) {
        val current = _state.value.selectedIds.toMutableSet()
        if (index in current) current.remove(index) else current.add(index)
        _state.value = _state.value.copy(selectedIds = current)
    }

    fun selectAll() {
        val info = _state.value.info ?: return
        _state.value = _state.value.copy(selectedIds = info.entries.indices.toSet())
    }

    fun deselectAll() {
        _state.value = _state.value.copy(selectedIds = emptySet())
    }

    fun downloadSelected() {
        val info = _state.value.info ?: return
        val selected = _state.value.selectedIds
        if (selected.isEmpty() || submitted) return
        submitted = true

        val source = VideoSource.fromUrl(url)

        viewModelScope.launch {
            val requests = selected.sorted().map { index ->
                val entry = info.entries[index]
                NewDownload(
                    url = entry.url, title = entry.title, thumbnail = entry.thumbnail, source = source,
                    formatId = Formats.COMPAT_DEFAULT, quality = "Best", isAudioOnly = false,
                    playlistId = url, playlistTitle = info.title,
                )
            }
            repository.enqueue(*requests.toTypedArray())
            _state.value = _state.value.copy(downloadStarted = true)
        }
    }

    fun retry() = extractPlaylist()
}
