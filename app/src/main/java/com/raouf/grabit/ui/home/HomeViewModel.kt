package com.raouf.grabit.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.EngineGate
import com.raouf.grabit.ui.components.DownloadActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class HomeTab { ALL, ACTIVE, COMPLETED }

sealed class DownloadItem {
    data class Single(val download: Download) : DownloadItem()
    data class PlaylistGroup(
        val playlistId: String,
        val title: String,
        val thumbnail: String?,
        val downloads: List<Download>,
    ) : DownloadItem() {
        val totalCount get() = downloads.size
        val completedCount get() = downloads.count { it.status == DownloadStatus.COMPLETED }
        val activeCount get() = downloads.count {
            it.status !in listOf(DownloadStatus.COMPLETED, DownloadStatus.PAUSED, DownloadStatus.FAILED)
        }
        val overallProgress get(): Float {
            if (downloads.isEmpty()) return 0f
            return downloads.sumOf { it.progress.toDouble() }.toFloat() / downloads.size
        }
        val isAllCompleted get() = completedCount == totalCount
        val latestCreatedAt get() = downloads.maxOfOrNull { it.createdAt } ?: 0L
    }
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    repository: DownloadRepository,
    private val gate: EngineGate,
) : ViewModel() {

    val actions = DownloadActions(repository, viewModelScope)

    private val _tab = MutableStateFlow(HomeTab.ALL)
    val tab = _tab.asStateFlow()

    /** null until the database has answered, so that the empty state does not flash. */
    val items = combine(repository.observeAll(), tab) { downloads, tab ->
        groupDownloads(
            when (tab) {
                HomeTab.ALL -> downloads
                HomeTab.ACTIVE -> downloads.filter { it.status != DownloadStatus.COMPLETED }
                HomeTab.COMPLETED -> downloads.filter { it.status == DownloadStatus.COMPLETED }
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val engineBroken = gate.ready.map { it == false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun retryEngine() { viewModelScope.launch { gate.init() } }

    private fun groupDownloads(downloads: List<Download>): List<DownloadItem> {
        val singles = mutableListOf<DownloadItem>()
        val playlistMap = mutableMapOf<String, MutableList<Download>>()

        for (dl in downloads) {
            if (dl.playlistId != null) {
                playlistMap.getOrPut(dl.playlistId) { mutableListOf() }.add(dl)
            } else {
                singles.add(DownloadItem.Single(dl))
            }
        }

        val playlists = playlistMap.map { (id, dls) ->
            DownloadItem.PlaylistGroup(
                playlistId = id,
                title = dls.firstOrNull()?.playlistTitle ?: "Playlist",
                thumbnail = dls.firstOrNull()?.thumbnail,
                downloads = dls,
            )
        }

        // Merge and sort by latest timestamp
        return (singles + playlists).sortedByDescending { item ->
            when (item) {
                is DownloadItem.Single -> item.download.createdAt
                is DownloadItem.PlaylistGroup -> item.latestCreatedAt
            }
        }
    }

    fun setTab(tab: HomeTab) { _tab.value = tab }

    fun deletePlaylistGroup(downloads: List<Download>, deleteFiles: Boolean) =
        downloads.forEach { actions.delete(it.id, deleteFiles) }
}
