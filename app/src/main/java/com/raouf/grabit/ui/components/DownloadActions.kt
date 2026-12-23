package com.raouf.grabit.ui.components

import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.engine.model.LiveProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Everything a download row can do, shared by the screens that list downloads. */
class DownloadActions(private val repository: DownloadRepository, private val scope: CoroutineScope) {
    fun progressOf(id: Long): Flow<LiveProgress?> = repository.progressOf(id)
    fun pause(id: Long) { scope.launch { repository.pause(id) } }
    fun resume(id: Long) { scope.launch { repository.resume(id) } }
    fun retry(id: Long) { scope.launch { repository.retry(id) } }
    fun redownload(download: Download) { scope.launch { repository.redownload(download) } }
    fun delete(id: Long, withFile: Boolean) { scope.launch { repository.delete(id, withFile) } }
    fun hide(id: Long) { scope.launch { repository.hideDownload(id) } }
    fun unhide(id: Long) { scope.launch { repository.unhideDownload(id) } }
    suspend fun log(id: Long): String = repository.log(id)
}
