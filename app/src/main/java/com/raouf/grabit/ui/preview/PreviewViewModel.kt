package com.raouf.grabit.ui.preview

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.data.downloader.VideoExtractor
import com.raouf.grabit.domain.model.VideoFormat
import com.raouf.grabit.domain.model.VideoInfo
import com.raouf.grabit.engine.ErrorClassifier
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.NewDownload
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PreviewState(
    val isLoading: Boolean = true,
    val info: VideoInfo? = null,
    val error: String? = null,
    /** The site is unreachable for now: the link can still be queued. */
    val canQueueForLater: Boolean = false,
    val selectedFormat: VideoFormat? = null,
    val downloadStarted: Boolean = false,
    val subtitlesEnabled: Boolean = false,
    val selectedSubLangs: Set<String> = emptySet(),
)

@HiltViewModel
class PreviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val extractor: VideoExtractor,
    private val repository: DownloadRepository,
) : ViewModel() {

    // Already decoded by the navigation library.
    private val url: String = savedStateHandle.get<String>("url").orEmpty()
    private var submitted = false

    private val _state = MutableStateFlow(PreviewState())
    val state = _state.asStateFlow()

    init {
        extractInfo()
    }

    private fun extractInfo(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _state.value = PreviewState(isLoading = true)
            try {
                val info = extractor.extract(url, forceRefresh = forceRefresh)
                _state.value = PreviewState(
                    isLoading = false,
                    info = info,
                    selectedFormat = info.formats.firstOrNull(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = PreviewState(
                    isLoading = false,
                    error = errorMessage(e),
                    canQueueForLater = ErrorClassifier.classify(e.message, e) == ErrorKind.NETWORK,
                )
            }
        }
    }

    fun selectFormat(format: VideoFormat) {
        _state.value = _state.value.copy(selectedFormat = format)
    }

    fun toggleSubtitles(enabled: Boolean) {
        _state.value = _state.value.copy(
            subtitlesEnabled = enabled,
            selectedSubLangs = if (enabled) {
                // Auto-select common languages if available
                val available = _state.value.info?.subtitleLanguages ?: emptyList()
                val defaults = listOf("en", "fr", "ar", "es")
                available.filter { it in defaults }.toSet().ifEmpty { available.take(3).toSet() }
            } else emptySet(),
        )
    }

    fun toggleSubLang(lang: String) {
        val current = _state.value.selectedSubLangs
        _state.value = _state.value.copy(
            selectedSubLangs = if (lang in current) current - lang else current + lang,
        )
    }

    fun startDownload() {
        val info = _state.value.info ?: return
        val format = _state.value.selectedFormat ?: return
        if (submitted) return
        submitted = true
        val subLangs = if (_state.value.subtitlesEnabled) _state.value.selectedSubLangs else emptySet()

        viewModelScope.launch {
            repository.enqueue(
                NewDownload(
                    url = info.url, title = info.title, thumbnail = info.thumbnail, source = info.source,
                    formatId = format.formatId, quality = format.quality, isAudioOnly = format.isAudioOnly,
                    subLangs = subLangs.joinToString(",").ifBlank { null },
                ),
            )
            _state.value = _state.value.copy(downloadStarted = true)
        }
    }

    fun queueForLater() {
        if (submitted) return
        submitted = true
        viewModelScope.launch {
            repository.enqueueLink(url)
            _state.value = PreviewState(isLoading = false, downloadStarted = true)
        }
    }

    fun retry() = extractInfo()

    fun refresh() = extractInfo(forceRefresh = true)
}
