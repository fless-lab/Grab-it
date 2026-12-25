package com.raouf.grabit.ui.home

import com.raouf.grabit.domain.model.FileKind
import androidx.annotation.StringRes
import com.raouf.grabit.str
import com.raouf.grabit.R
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

enum class HomeFilter(@StringRes val label: Int, @StringRes val none: Int) {
    ALL(R.string.all, R.string.nothing_yet), VIDEOS(R.string.videos, R.string.no_videos_yet), MUSIC(R.string.music, R.string.no_music_yet),
    OTHERS(R.string.other_files, R.string.no_other_file_yet);

    fun keeps(download: Download): Boolean = when (this) {
        ALL -> true
        VIDEOS -> download.kind == FileKind.VIDEO
        MUSIC -> download.kind == FileKind.AUDIO
        OTHERS -> !download.kind.isMedia
    }
}

enum class HomeSort(@StringRes val label: Int) { NEWEST(R.string.newest_first), NAME(R.string.by_name), SIZE(R.string.largest_first) }

/** What is still on its way, and what is on the phone. */
data class Library(val coming: List<DownloadItem>, val here: List<DownloadItem>, val hasOthers: Boolean = false) {
    val isEmpty get() = coming.isEmpty() && here.isEmpty()
}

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

    private val _filter = MutableStateFlow(HomeFilter.ALL)
    val filter = _filter.asStateFlow()
    private val _sort = MutableStateFlow(HomeSort.NEWEST)
    val sort = _sort.asStateFlow()

    /** null until the database has answered, so that the empty state does not flash. */
    val library = combine(repository.observeAll(), filter, sort) { downloads, filter, sort ->
        val kept = downloads.filter(filter::keeps)
        val (here, coming) = groupDownloads(kept).partition { it.isHere }
        Library(coming, sorted(here, sort), downloads.any { !it.kind.isMedia })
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
                title = dls.firstOrNull()?.playlistTitle ?: str(R.string.playlist),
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

    fun setFilter(filter: HomeFilter) { _filter.value = filter }
    fun setSort(sort: HomeSort) { _sort.value = sort }

    /** Pauses everything that runs or waits; with nothing to pause, starts what was paused again. */
    fun pauseOrResume(items: List<DownloadItem>) {
        val files = items.flatMap { it.files }
        val pausable = files.filter { it.status.canPause }
        if (pausable.isNotEmpty()) pausable.forEach { actions.pause(it.id) }
        else files.filter { it.status == DownloadStatus.PAUSED }.forEach { actions.resume(it.id) }
    }

    fun deletePlaylistGroup(downloads: List<Download>, deleteFiles: Boolean) =
        downloads.forEach { actions.delete(it.id, deleteFiles) }
}

val DownloadStatus.canPause get() = this != DownloadStatus.COMPLETED && this != DownloadStatus.PAUSED && this != DownloadStatus.FAILED

val DownloadItem.files: List<Download>
    get() = when (this) {
        is DownloadItem.Single -> listOf(download)
        is DownloadItem.PlaylistGroup -> downloads
    }

private val DownloadItem.isHere get() = files.all { it.status == DownloadStatus.COMPLETED }

private val DownloadItem.name
    get() = when (this) {
        is DownloadItem.Single -> download.title
        is DownloadItem.PlaylistGroup -> title
    }

/** [items] come newest first. */
internal fun sorted(items: List<DownloadItem>, sort: HomeSort): List<DownloadItem> = when (sort) {
    HomeSort.NEWEST -> items
    HomeSort.NAME -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    HomeSort.SIZE -> items.sortedByDescending { item -> item.files.sumOf { it.fileSize ?: 0L } }
}
