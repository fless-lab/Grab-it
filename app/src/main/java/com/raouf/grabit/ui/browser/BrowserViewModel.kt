package com.raouf.grabit.ui.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.prefs.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BrowserViewModel @Inject constructor(val tabs: BrowserTabs, private val prefs: UserPreferences) : ViewModel() {

    val staySignedIn = prefs.staySignedIn.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setStaySignedIn(value: Boolean) = viewModelScope.launch { prefs.setStaySignedIn(value) }
}
