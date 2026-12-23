package com.raouf.grabit.ui.safezone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.ui.components.DownloadActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class SafeZoneViewModel @Inject constructor(repository: DownloadRepository) : ViewModel() {

    val actions = DownloadActions(repository, viewModelScope)

    val hiddenDownloads = repository.observeHidden()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
