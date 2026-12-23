package com.raouf.grabit.ui.browser

import android.webkit.WebStorage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.engine.BrowserSessions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BrowserViewModel @Inject constructor(
    private val sessions: BrowserSessions,
    private val prefs: UserPreferences,
    private val dao: DownloadDao,
) : ViewModel() {

    val staySignedIn = prefs.staySignedIn.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // The system may have ended the app before the last visit was erased
        if (!leftoversErased) {
            leftoversErased = true
            viewModelScope.launch { eraseVisit() }
        }
    }

    fun setStaySignedIn(value: Boolean) {
        viewModelScope.launch { prefs.setStaySignedIn(value) }
    }

    fun rememberAgent(userAgent: String) = sessions.rememberAgent(userAgent)

    fun clearData() {
        sessions.clear()
        WebStorage.getInstance().deleteAllData()
    }

    /**
     * The browser itself was closed, not just covered by a preview: that one still needs the account. Runs on after
     * this screen is gone.
     */
    override fun onCleared() {
        CoroutineScope(Dispatchers.Main).launch { eraseVisit() }
    }

    private suspend fun eraseVisit() {
        if (prefs.staySignedIn.first()) return
        sessions.clear(keepFiles = dao.countNeedingAccount() > 0)
        WebStorage.getInstance().deleteAllData()
    }

    private companion object {
        /** Per app start. */
        var leftoversErased = false
    }
}
