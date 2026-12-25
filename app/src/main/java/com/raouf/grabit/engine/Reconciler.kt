package com.raouf.grabit.engine

import com.raouf.grabit.engine.torrent.torrentKey
import com.raouf.grabit.engine.torrent.TorrentEngine
import android.content.Context
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.domain.model.DownloadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Repairs what a killed process left behind. Safe to run at any time, including during downloads. */
class Reconciler @Inject constructor(
    private val dao: DownloadDao,
    private val engine: DownloadEngine,
    private val files: FileAccess,
    private val logs: DownloadLogStore,
    private val torrents: TorrentEngine,
    @ApplicationContext private val ctx: Context,
) {
    /** Returns the number of rows changed. */
    suspend fun reconcile(): Int = withContext(Dispatchers.IO) {
        // Listed before reading rows: a row is always inserted before its work dir exists.
        val workDirs = DownloadEngine.workRoot(ctx).listFiles().orEmpty()
        val logIds = logs.ids()

        var changed = engine.requeueInterrupted()
        val rows = dao.getAll()
        rows.filter { it.status == DownloadStatus.COMPLETED.name }.forEach { row ->
            val missing = row.filePath == null || !isSameFile(files.size(row.filePath), row.fileSize)
            if (missing != row.fileMissing) {
                dao.setFileMissing(row.id, missing)
                changed++
            }
        }

        val finished = setOf(DownloadStatus.COMPLETED.name)
        val inUse = rows.filter { it.status !in finished }.map { "${it.id}" }.toSet()
        workDirs.filter { it.name !in inUse }.forEach { it.deleteRecursively() }
        torrents.tidy(rows.filter { it.status !in finished }.mapNotNull { torrentKey(it.url) }.toSet())
        val known = rows.map { it.id }.toSet()
        logIds.filter { it !in known }.forEach(logs::delete)
        changed
    }
}
