package com.raouf.grabit.ui.settings

import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.model.DownloadHours
import com.raouf.grabit.str
import com.raouf.grabit.R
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
    private val tabStore: com.raouf.grabit.ui.browser.TabStore,
    private val prefs: UserPreferences,
    private val repository: DownloadRepository,
    private val gate: EngineGate,
    private val scheduler: DownloadScheduler,
    private val engine: DownloadEngine,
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
    val reopenTabs = prefs.reopenTabs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    fun setReopenTabs(v: Boolean) {
        viewModelScope.launch {
            prefs.setReopenTabs(v)
            // The browser may not have been opened since the app started
            if (!v) tabStore.clear()
        }
    }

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
    val chargingOnly = prefs.chargingOnly
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val hoursOn = prefs.hoursOn
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val hours = prefs.hours
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DownloadHours(23 * 60, 7 * 60))
    val torrentUpload = prefs.torrentUpload
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 500L shl 10)
    val torrentUploads = listOf(50L shl 10, 100L shl 10, 500L shl 10, 2L shl 20, 0L)

    val speedLimit = prefs.speedLimit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    /** Bytes per second. */
    val speedLimits = listOf(0L, 512L shl 10, 1L shl 20, 2L shl 20, 5L shl 20, 10L shl 20)

    fun setWifiOnly(v: Boolean) = setRule { setWifiOnly(v) }
    fun setChargingOnly(v: Boolean) = setRule { setChargingOnly(v) }
    fun setHoursOn(v: Boolean) = setRule { setHoursOn(v) }
    fun setHours(hours: DownloadHours) = setRule { setHours(hours) }

    private fun setRule(change: suspend UserPreferences.() -> Unit) {
        viewModelScope.launch {
            prefs.change()
            scheduler.onRulesChanged()
        }
    }

    fun setTorrentUpload(bytesPerSecond: Long) {
        viewModelScope.launch { prefs.setTorrentUpload(bytesPerSecond) }
    }

    fun setSpeedLimit(bytesPerSecond: Long) {
        viewModelScope.launch {
            prefs.setSpeedLimit(bytesPerSecond)
            engine.onSpeedLimitChanged()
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
                UpdateOutcome.UPDATED -> str(R.string.updated)
                UpdateOutcome.ALREADY_UP_TO_DATE, UpdateOutcome.SKIPPED_RECENT -> str(R.string.already_up_to_date)
                UpdateOutcome.FAILED -> str(R.string.update_failed_check_your_connection_then)
            }
        }
    }

    private companion object {
        val UPDATING get() = str(R.string.updating_once_current_downloads_finish)
    }
}
