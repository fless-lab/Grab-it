package com.raouf.grabit.data

import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.DownloadLogStore
import com.raouf.grabit.engine.FileAccess
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.engine.host.DownloadScheduler
import com.raouf.grabit.engine.host.EngineNotifications
import com.raouf.grabit.engine.model.LiveProgress
import com.raouf.grabit.engine.model.NewDownload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What screens use to read and control downloads. */
@Singleton
class DownloadRepository @Inject constructor(
    private val dao: DownloadDao,
    private val engine: DownloadEngine,
    private val scheduler: DownloadScheduler,
    private val notifications: EngineNotifications,
    private val files: FileAccess,
    private val logs: DownloadLogStore,
) {
    fun observeAll(): Flow<List<Download>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeHidden(): Flow<List<Download>> = dao.observeHidden().map { list -> list.map { it.toDomain() } }

    suspend fun getById(id: Long): Download? = dao.getById(id)?.toDomain()

    fun progressOf(id: Long): Flow<LiveProgress?> = engine.progressOf(id)

    suspend fun enqueue(vararg requests: NewDownload) {
        requests.forEach { engine.enqueue(it) }
        scheduler.kick()
    }

    /** Queues a bare link in the best quality. Works offline: the title is filled in once the site is reachable. */
    suspend fun enqueueLink(url: String) = enqueue(
        NewDownload(
            url = url, title = url, thumbnail = null, source = VideoSource.fromUrl(url),
            formatId = Formats.COMPAT_DEFAULT, quality = "Best", isAudioOnly = false,
        ),
    )

    suspend fun pause(id: Long) = engine.pause(id)

    suspend fun resume(id: Long) {
        engine.resume(id)
        scheduler.kick()
    }

    suspend fun retry(id: Long) {
        notifications.clearResult(id)
        engine.retry(id)
        scheduler.kick()
    }

    /** Fetches a download again with the same choices, replacing its entry. */
    suspend fun redownload(download: Download) {
        val row = dao.getById(download.id) ?: return
        enqueue(
            NewDownload(
                url = row.url, title = row.title, thumbnail = row.thumbnail, source = download.source,
                formatId = row.formatId, quality = row.quality, isAudioOnly = row.isAudioOnly, subLangs = row.subLangs,
                playlistId = row.playlistId, playlistTitle = row.playlistTitle, cookiesPath = row.cookiesPath,
                userAgent = row.userAgent,
            ),
        )
        delete(row.id, withFile = false)
    }

    suspend fun delete(id: Long, withFile: Boolean) = withContext(Dispatchers.IO) {
        val row = dao.getById(id) ?: return@withContext
        notifications.clearResult(id)
        if (row.status == DownloadStatus.COMPLETED.name) {
            if (withFile) row.filePath?.let(files::delete)
            dao.delete(id)
            logs.delete(id)
        } else {
            engine.cancel(id)
        }
    }

    suspend fun log(id: Long): String = withContext(Dispatchers.IO) { logs.read(id) }

    suspend fun hideDownload(id: Long) = dao.hide(id)

    suspend fun unhideDownload(id: Long) = dao.unhide(id)

    suspend fun completedCount(): Int = dao.completedCount()

    suspend fun totalDownloadedBytes(): Long = dao.totalDownloadedBytes()
}
