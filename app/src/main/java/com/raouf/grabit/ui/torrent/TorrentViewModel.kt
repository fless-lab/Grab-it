package com.raouf.grabit.ui.torrent

import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.PhoneState
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.FileKind
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.engine.direct.DirectBackend
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.model.NewDownload
import com.raouf.grabit.engine.torrent.Torrent
import com.raouf.grabit.engine.torrent.TorrentEngine
import com.raouf.grabit.engine.torrent.isMagnet
import com.raouf.grabit.engine.torrent.torrentKey
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

data class TorrentState(
    val isLoading: Boolean = true,
    val torrent: Torrent? = null,
    val error: String? = null,
    /** Numbers of files. */
    val selected: Set<Int> = emptySet(),
    val here: Set<Int> = emptySet(),
    val downloadStarted: Boolean = false,
) {
    val all: Set<Int> get() = torrent?.files?.map { it.index }?.toSet().orEmpty()
    val bytes: Long get() = torrent?.files?.filter { it.index in selected }?.sumOf { it.bytes } ?: 0
}

@HiltViewModel
class TorrentViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val torrents: TorrentEngine,
    private val direct: DirectBackend,
    private val repository: DownloadRepository,
    private val phone: PhoneState,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    // Already decoded by the navigation library.
    private val url: String = savedStateHandle.get<String>("url").orEmpty()
    private var loading: Job? = null
    private var submitted = false

    private val _state = MutableStateFlow(TorrentState())
    val state = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch {
            _state.value = TorrentState()
            _state.value = try {
                val torrent = if (isMagnet(url)) torrents.open(url) else torrents.keep(content())
                val here = repository.observeAll().first()
                    .filter { it.status != DownloadStatus.FAILED && !it.fileMissing && torrentKey(it.url) == torrent.key }
                    .mapNotNull { Formats.torrentFile(it.formatId) }.toSet()
                TorrentState(isLoading = false, torrent = torrent, here = here).let { it.copy(selected = it.all - here) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val offline = isMagnet(url) && !phone.isOnline()
                TorrentState(isLoading = false, error = if (offline) errorMessage(ErrorKind.NETWORK.name) else errorMessage(e))
            }
        }
    }

    private suspend fun content(): ByteArray = if (url.startsWith("content://")) withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(Uri.parse(url))?.use { it.readBytes() }
        } catch (e: SecurityException) {
            throw IOException("The other app doesn't share this file any more", e)
        } ?: throw IOException("Unreadable file")
    } else direct.read(url)

    fun toggle(index: Int) = _state.update { it.copy(selected = if (index in it.selected) it.selected - index else it.selected + index) }

    fun toggleAll() = _state.update { it.copy(selected = if (it.selected == it.all) emptySet() else it.all) }

    fun downloadSelected() {
        val now = _state.value
        val torrent = now.torrent ?: return
        if (now.selected.isEmpty() || submitted) return
        submitted = true
        viewModelScope.launch {
            val requests = torrent.files.filter { it.index in now.selected }.sortedWith(byName).map { file ->
                NewDownload(
                    url = torrent.link, title = file.title, thumbnail = null, source = VideoSource.OTHER,
                    formatId = Formats.torrent(file.index), quality = file.extension.uppercase(),
                    isAudioOnly = FileKind.of(file.extension) == FileKind.AUDIO,
                    playlistId = "torrent:${torrent.key}".takeIf { torrent.files.size > 1 }, playlistTitle = torrent.name.takeIf { torrent.files.size > 1 },
                )
            }
            repository.enqueue(*requests.toTypedArray())
            _state.update { it.copy(downloadStarted = true) }
        }
    }

    companion object {
        private val number = Regex("\\d+")

        /** Episode 2 comes before episode 10. */
        val byName: Comparator<com.raouf.grabit.engine.torrent.TorrentFile> =
            compareBy(String.CASE_INSENSITIVE_ORDER) { file -> number.replace(file.path) { it.value.padStart(12, '0') } }
    }
}
