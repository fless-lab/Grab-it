package com.raouf.grabit.data

import com.raouf.grabit.engine.torrent.torrentKey
import com.raouf.grabit.engine.torrent.TorrentEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import com.raouf.grabit.engine.isSameFile
import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.data.db.PlayListDao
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
    private val lists: PlayListDao,
    private val dao: DownloadDao,
    private val engine: DownloadEngine,
    private val scheduler: DownloadScheduler,
    private val notifications: EngineNotifications,
    private val files: FileAccess,
    private val logs: DownloadLogStore,
    private val torrents: TorrentEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun observeAll(): Flow<List<Download>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    /** A list made by the user, in its order. */
    fun observeList(id: Long): Flow<List<Download>> = lists.observeItems(id).map { list -> list.map { it.toDomain() } }

    fun observeHidden(): Flow<List<Download>> = dao.observeHidden().map { list -> list.map { it.toDomain() } }

    suspend fun getById(id: Long): Download? = dao.getById(id)?.toDomain()

    fun progressOf(id: Long): Flow<LiveProgress?> = engine.progressOf(id)

    /** Finishes even if the screen that asked is closed meanwhile. */
    suspend fun enqueue(vararg requests: NewDownload): List<Long> = scope.async {
        engine.enqueueAll(requests.toList()).also { scheduler.kick() }
    }.await()

    /** Queues a bare link in the best quality. Works offline: the title is filled in once the site is reachable. */
    suspend fun enqueueLink(url: String, soundOnly: Boolean = false) = enqueue(
        NewDownload(
            url = url, title = url, thumbnail = null, source = VideoSource.fromUrl(url),
            formatId = if (soundOnly) Formats.AUDIO else Formats.COMPAT_DEFAULT,
            quality = if (soundOnly) Formats.MP3 else Formats.BEST, isAudioOnly = soundOnly,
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
        val new = enqueue(
            NewDownload(
                url = row.url, title = row.title, thumbnail = row.thumbnail, source = download.source,
                formatId = row.formatId, quality = row.quality, isAudioOnly = row.isAudioOnly, subLangs = row.subLangs,
                playlistId = row.playlistId, playlistTitle = row.playlistTitle, cookiesPath = row.cookiesPath,
                userAgent = row.userAgent, isHidden = row.isHidden, referer = row.referer,
            ),
        ).single()
        lists.replace(row.id, new) // It keeps its place in the user's lists
        delete(row.id, withFile = false)
    }

    suspend fun delete(id: Long, withFile: Boolean) = withContext(Dispatchers.IO) {
        val row = dao.getById(id) ?: return@withContext
        notifications.clearResult(id)
        lists.forget(id)
        if (row.status == DownloadStatus.COMPLETED.name) {
            if (withFile) row.filePath?.takeIf { ownsFile(row, it) }?.let(files::delete)
            dao.delete(id)
            logs.delete(id)
        } else {
            engine.cancel(id)
            if (torrentKey(row.url) != null) torrents.tidy(dao.getAll().filter { it.status != DownloadStatus.COMPLETED.name }.mapNotNull { torrentKey(it.url) }.toSet())
        }
    }

    /** After a file is removed by hand, a later download can take the same name: that file is not this entry's. */
    private suspend fun ownsFile(row: DownloadEntity, path: String): Boolean =
        dao.countByPath(path) <= 1 && isSameFile(files.size(path), row.fileSize)

    suspend fun log(id: Long): String = withContext(Dispatchers.IO) { logs.read(id) }

    suspend fun hideDownload(id: Long) = dao.hide(id)

    suspend fun unhideDownload(id: Long) = dao.unhide(id)

    suspend fun completedCount(): Int = dao.completedCount()

    suspend fun totalDownloadedBytes(): Long = dao.totalDownloadedBytes()
}
