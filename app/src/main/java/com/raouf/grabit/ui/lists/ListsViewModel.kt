package com.raouf.grabit.ui.lists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.raouf.grabit.data.db.PlayListDao
import com.raouf.grabit.data.db.PlayListEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ListsViewModel @Inject constructor(private val dao: PlayListDao) : ViewModel() {

    /** null until the database has answered. */
    val lists = dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun create(name: String, firstDownload: Long? = null) = viewModelScope.launch {
        val id = dao.create(PlayListEntity(name = name.trim()))
        firstDownload?.let { dao.add(id, it) }
    }

    fun add(listId: Long, downloadId: Long) = viewModelScope.launch { dao.add(listId, downloadId) }
}

@HiltViewModel
class ListDetailViewModel @Inject constructor(saved: SavedStateHandle, private val dao: PlayListDao) : ViewModel() {

    val id: Long = saved.get<Long>("listId") ?: 0L
    val name = dao.observeName(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")
    val items = dao.observeItems(id).map { rows -> rows.map { it.toDomain() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val others = dao.observeOthers(id).map { rows -> rows.map { it.toDomain() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun addAll(downloadIds: List<Long>) = viewModelScope.launch { dao.addAll(id, downloadIds) }
    fun rename(name: String) = viewModelScope.launch { dao.rename(id, name.trim()) }
    fun remove(downloadId: Long) = viewModelScope.launch { dao.remove(id, downloadId) }
    fun swap(a: Long, b: Long) = viewModelScope.launch { dao.swap(id, a, b) }
    fun delete() = viewModelScope.launch { dao.delete(id) }
}
