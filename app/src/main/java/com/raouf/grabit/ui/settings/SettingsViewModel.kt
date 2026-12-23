package com.raouf.grabit.ui.settings

import com.raouf.grabit.ui.player.PlayerChoices
import com.raouf.grabit.ui.theme.ThemeMode
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.engine.EngineGate
import com.raouf.grabit.engine.UpdateOutcome
import com.raouf.grabit.engine.host.DownloadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefs: UserPreferences,
    private val repository: DownloadRepository,
    private val gate: EngineGate,
    private val scheduler: DownloadScheduler,
    private val player: PlayerChoices,
) : ViewModel() {

    private val _totalDownloads = MutableStateFlow(0)
    val totalDownloads = _totalDownloads.asStateFlow()

    private val _totalBytes = MutableStateFlow(0L)
    val totalBytes = _totalBytes.asStateFlow()

    init {
        viewModelScope.launch {
            _totalDownloads.value = repository.completedCount()
            _totalBytes.value = repository.totalDownloadedBytes()
        }
    }

    val themeMode = prefs.themeMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.PHONE)

    val staySignedIn = prefs.staySignedIn.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    fun setStaySignedIn(v: Boolean) { viewModelScope.launch { prefs.setStaySignedIn(v) } }

    private val _background = MutableStateFlow(player.background)
    val background = _background.asStateFlow()
    fun setBackground(v: Boolean) { player.background = v; _background.value = v }

    val quickMode = prefs.quickMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val autoSubfolder = prefs.autoSubfolder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val clipboardMonitor = prefs.clipboardMonitor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val downloadDir = prefs.downloadDirUri
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setThemeMode(mode: ThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }
    fun setQuickMode(v: Boolean) { viewModelScope.launch { prefs.setQuickMode(v) } }
    fun setAutoSubfolder(v: Boolean) { viewModelScope.launch { prefs.setAutoSubfolder(v) } }
    fun setClipboardMonitor(v: Boolean) { viewModelScope.launch { prefs.setClipboardMonitor(v) } }
    fun setDownloadDir(uri: String) { viewModelScope.launch { prefs.setDownloadDir(uri) } }

    val appLock = prefs.appLock
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val hideFromGallery = prefs.hideFromGallery
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val autoUpdate = prefs.autoUpdate
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val wifiOnly = prefs.wifiOnly
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setAppLock(v: Boolean) { viewModelScope.launch { prefs.setAppLock(v) } }
    fun setHideFromGallery(v: Boolean) { viewModelScope.launch { prefs.setHideFromGallery(v) } }
    fun setAutoUpdate(v: Boolean) { viewModelScope.launch { prefs.setAutoUpdate(v) } }
    fun setWifiOnly(v: Boolean) {
        viewModelScope.launch {
            prefs.setWifiOnly(v)
            scheduler.onNetworkSettingChanged()
        }
    }

    val maxConcurrent = prefs.maxConcurrent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 3)
    val maxQuality = prefs.maxQuality
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setMaxConcurrent(count: Int) { viewModelScope.launch { prefs.setMaxConcurrent(count) } }
    fun setMaxQuality(v: Boolean) { viewModelScope.launch { prefs.setMaxQuality(v) } }

    val engineVersion = gate.version

    private val _engineUpdate = MutableStateFlow<String?>(null)
    /** What the update button is doing or did; null before it is used. */
    val engineUpdate = _engineUpdate.asStateFlow()

    fun updateEngine() {
        if (_engineUpdate.value == UPDATING) return
        viewModelScope.launch {
            _engineUpdate.value = UPDATING
            _engineUpdate.value = when (gate.update(force = true)) {
                UpdateOutcome.UPDATED -> "Updated"
                UpdateOutcome.ALREADY_UP_TO_DATE, UpdateOutcome.SKIPPED_RECENT -> "Already up to date"
                UpdateOutcome.FAILED -> "Update failed. Check your connection, then retry."
            }
        }
    }

    private companion object {
        const val UPDATING = "Updating, once current downloads finish…"
    }
}
