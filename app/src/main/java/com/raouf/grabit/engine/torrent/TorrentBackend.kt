package com.raouf.grabit.engine.torrent

import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.engine.BackendEvent
import com.raouf.grabit.engine.DownloadBackend
import com.raouf.grabit.engine.DownloadLogStore
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.engine.PartNote
import com.raouf.grabit.engine.Prepared
import com.raouf.grabit.engine.direct.RemoteFile
import com.raouf.grabit.engine.model.EngineSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** One file of a torrent per download. */
@Singleton
class TorrentBackend @Inject constructor(
    private val torrents: TorrentEngine,
    private val settings: EngineSettings,
    private val logs: DownloadLogStore,
) : DownloadBackend {

    override suspend fun accepts(item: DownloadEntity): Boolean = Formats.torrentFile(item.formatId) != null

    override suspend fun prepare(item: DownloadEntity): Prepared {
        val torrent = torrents.open(item.url)
        val file = fileOf(torrent, item)
        return Prepared(
            title = file.title,
            totalBytes = file.bytes,
            streams = mapOf(Formats.FILE to file.bytes),
            note = PartNote(null, listOf(PartNote.Part(Formats.FILE, file.extension, file.bytes)), torrents.folderOf(torrent.key, file.index).path)
                .takeIf { RemoteFile.isMedia(file.extension) },
        )
    }

    override suspend fun download(item: DownloadEntity, prepared: Prepared, workDir: File, emit: (BackendEvent) -> Unit): File {
        val file = fileOf(torrents.open(item.url), item)
        val finished = File(workDir, "${Formats.FILE}.${file.extension}")
        if (finished.isFile && finished.length() == file.bytes) return finished
        logs.append(item.id, "torrent file ${file.index}, ${file.bytes} bytes")
        val part = torrents.fetch(item.url, file.index, RemoteFile.isMedia(file.extension), settings.speedLimit()) { progress ->
            emit(
                BackendEvent.Progress(
                    fraction = (progress.done.toDouble() / progress.total).toFloat(), downloadedBytes = progress.done, totalBytes = progress.total,
                    speedBytesPerSec = progress.bytesPerSecond,
                    etaSeconds = progress.bytesPerSecond?.takeIf { it > 0 }?.let { (progress.total - progress.done) / it },
                ),
            )
        }
        return withContext(Dispatchers.IO) {
            if (part.length() != file.bytes) throw IOException("Connection reset: the file isn't complete")
            if (!part.renameTo(finished)) throw IOException("Cannot move the finished file")
            finished
        }
    }

    private fun fileOf(torrent: Torrent, item: DownloadEntity): TorrentFile =
        torrent.files.find { it.index == Formats.torrentFile(item.formatId) } ?: throw IOException("Unsupported URL: no such file in this torrent")
}
