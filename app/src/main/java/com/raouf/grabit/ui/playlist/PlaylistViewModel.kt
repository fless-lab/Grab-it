package com.raouf.grabit.ui.playlist

import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.data.downloader.VideoExtractor
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.PlaylistInfo
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.model.NewDownload
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
import java.net.URISyntaxException
import javax.inject.Inject

/** What to keep of every video of a list. Heights are limits: a video that doesn't go that high comes as it is. */
enum class ListFormat(@StringRes private val title: Int?, private val height: Int? = null) {
    BEST(R.string.best_picture), FULL_HD(null, 1080), HD(null, 720), SMALL(null, 480), SOUND(R.string.sound_only_mp3);

    val label: String get() = title?.let { str(it) } ?: "${height}p"

    val formatId: String
        get() = when {
            this == SOUND -> Formats.AUDIO
            height == null -> Formats.COMPAT_DEFAULT
            else -> Formats.upTo(height)
        }

    /** Shown on the download. */
    val quality: String get() = if (this == SOUND) Formats.MP3 else if (height == null) Formats.BEST else "${height}p"
}

data class PlaylistState(
    val isLoading: Boolean = true,
    val info: PlaylistInfo? = null,
    val error: String? = null,
    val format: ListFormat = ListFormat.BEST,
    /** Positions in the list. */
    val selected: Set<Int> = emptySet(),
    /** Already on the phone as video, and as sound. */
    val videosHere: Set<Int> = emptySet(),
    val soundsHere: Set<Int> = emptySet(),
    val downloadStarted: Boolean = false,
) {
    val here: Set<Int> get() = if (format == ListFormat.SOUND) soundsHere else videosHere

    /** Nothing is fetched twice unless asked for. */
    fun withFormat(format: ListFormat): PlaylistState {
        val untouched = selected.isNotEmpty() && selected == all - here
        return copy(format = format).let { if (untouched) it.copy(selected = it.all - it.here) else it }
    }

    val all: Set<Int> get() = info?.entries?.indices?.toSet().orEmpty()
}

private const val CHOSEN_AT_FIRST = 100

/** Where people come for the music. */
internal fun isMusicSite(url: String): Boolean {
    val host = try { URI(url).host } catch (_: URISyntaxException) { null }?.lowercase() ?: return false
    return listOf("music.youtube.com", "soundcloud.com", "bandcamp.com", "mixcloud.com", "audiomack.com").any { host == it || host.endsWith(".$it") }
}

/** Asking for the sound, or coming from where people come for music, starts on the sound. */
internal fun firstFormat(url: String, soundAsked: Boolean): ListFormat = if (soundAsked || isMusicSite(url)) ListFormat.SOUND else ListFormat.BEST

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val extractor: VideoExtractor,
    private val repository: DownloadRepository,
) : ViewModel() {

    // Already decoded by the navigation library.
    private val url: String = savedStateHandle.get<String>("url").orEmpty()
    private val soundAsked = savedStateHandle.get<Boolean>("sound") == true
    private var submitted = false

    private val _state = MutableStateFlow(PlaylistState())
    val state = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = PlaylistState()
            _state.value = try {
                val info = extractor.extractPlaylist(url)
                val done = repository.observeAll().first().filter { it.status == DownloadStatus.COMPLETED && !it.fileMissing }
                fun here(sound: Boolean) = done.filter { it.isAudioOnly == sound }.map(Download::url).toSet()
                    .let { links -> info.entries.indices.filter { info.entries[it].url in links }.toSet() }
                val state = PlaylistState(
                    isLoading = false, info = info, videosHere = here(sound = false), soundsHere = here(sound = true),
                    format = firstFormat(url, soundAsked),
                )
                // A whole channel is rarely wanted by accident
                state.copy(selected = if (info.entries.size > CHOSEN_AT_FIRST) emptySet() else state.all - state.here)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PlaylistState(isLoading = false, error = errorMessage(e))
            }
        }
    }

    fun choose(format: ListFormat) = _state.update { it.withFormat(format) }

    fun toggle(index: Int) = _state.update { it.copy(selected = if (index in it.selected) it.selected - index else it.selected + index) }

    fun toggleAll() = _state.update { it.copy(selected = if (it.selected == it.all) emptySet() else it.all) }

    fun downloadSelected() {
        val now = _state.value
        val info = now.info ?: return
        if (now.selected.isEmpty() || submitted) return
        submitted = true
        val source = VideoSource.fromUrl(url)
        viewModelScope.launch {
            val requests = now.selected.sorted().map { index ->
                val entry = info.entries[index]
                NewDownload(
                    url = entry.url, title = entry.title, thumbnail = entry.thumbnail, source = source,
                    formatId = now.format.formatId, quality = now.format.quality, isAudioOnly = now.format == ListFormat.SOUND,
                    playlistId = url, playlistTitle = info.title,
                )
            }
            repository.enqueue(*requests.toTypedArray())
            _state.update { it.copy(downloadStarted = true) }
        }
    }
}
