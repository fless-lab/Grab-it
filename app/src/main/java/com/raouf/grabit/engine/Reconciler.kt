package com.raouf.grabit.engine

import com.raouf.grabit.engine.torrent.torrentKey
import com.raouf.grabit.engine.torrent.TorrentEngine
import android.content.Context
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.domain.model.DownloadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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
            val size = row.filePath?.let(files::size)
            val missing = !isSameFile(size, row.fileSize)
            // Version 1 of the app didn't note sizes
            if (size != null && size > 0 && (row.fileSize ?: 0) <= 0) dao.setFileSize(row.id, size)
            if (missing != row.fileMissing) {
                dao.setFileMissing(row.id, missing)
                changed++
            }
        }

        val finished = setOf(DownloadStatus.COMPLETED.name)
        val inUse = rows.filter { it.status !in finished }.map { "${it.id}" }.toSet()
        workDirs.filter { it.name !in inUse }.forEach { it.deleteRecursively() }
        torrents.tidy(rows.filter { it.status !in finished }.mapNotNull { torrentKey(it.url) }.toSet())
        File(ctx.cacheDir, "grabit_tmp").deleteRecursively() // Where version 1 of the app worked
        val known = rows.map { it.id }.toSet()
        logIds.filter { it !in known }.forEach(logs::delete)
        changed
    }
}
