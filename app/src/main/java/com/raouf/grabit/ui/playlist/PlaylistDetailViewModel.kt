package com.raouf.grabit.ui.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.ui.components.DownloadActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    repository: DownloadRepository,
) : ViewModel() {

    private val playlistId: String = run {
        val raw = savedStateHandle.get<String>("playlistId") ?: ""
        try { java.net.URLDecoder.decode(raw, "UTF-8") } catch (_: IllegalArgumentException) { raw }
    }

    val actions = DownloadActions(repository, viewModelScope)

    val downloads = repository.observeAll()
        .map { all -> all.filter { it.playlistId == playlistId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
