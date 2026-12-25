package com.raouf.grabit.ui.browser

import kotlinx.coroutines.flow.map
import com.google.gson.Gson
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

    val favorites = prefs.favorites.map(::favoritesOf).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun toggleFavorite(url: String, title: String) = viewModelScope.launch {
        prefs.editFavorites { Gson().toJson(toggled(favoritesOf(it), url, title)) }
    }

    fun setStaySignedIn(value: Boolean) = viewModelScope.launch { prefs.setStaySignedIn(value) }
}
