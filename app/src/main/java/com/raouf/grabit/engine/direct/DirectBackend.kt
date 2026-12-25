package com.raouf.grabit.engine.direct

import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.BackendEvent
import com.raouf.grabit.engine.BootId
import com.raouf.grabit.engine.DownloadBackend
import com.raouf.grabit.engine.DownloadLogStore
import com.raouf.grabit.engine.FoundKind
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.engine.PartNote
import com.raouf.grabit.engine.Prepared
import com.raouf.grabit.engine.SiteSession
import com.raouf.grabit.engine.SiteSessions
import com.raouf.grabit.engine.model.EngineSettings
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A file at an address, and the account it needed. */
data class FoundFile(val remote: RemoteFile, val session: SiteSession?)

/** Files with an address of their own: archives, apps, documents, videos and music outside any page. */
@Singleton
class DirectBackend @Inject constructor(
    private val settings: EngineSettings,
    private val sessions: SiteSessions,
    private val logs: DownloadLogStore,
    boot: BootId,
) : DownloadBackend {

    private val downloads = DirectDownload(
        OkHttpClient.Builder()
            // The newer protocol would send everything through one connection
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(DirectDownload.CONNECTIONS, 1, TimeUnit.MINUTES))
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .build(),
        boot,
    )
    private val known = ConcurrentHashMap<Long, FoundFile>()

    /** Null when the address leads to a page, or to a broadcast without an end. */
    suspend fun find(url: String, referer: String?): FoundFile? {
        val found = try {
            downloads.look(url, callerOf(null, null, referer))?.let { FoundFile(it, null) }
        } catch (e: DirectDownload.HttpException) {
            if (e.code != 401 && e.code != 403) throw e
            val session = sessions.open(url) ?: throw e
            downloads.look(url, callerOf(session.cookiesPath, session.userAgent, referer))?.let { FoundFile(it, session) }
        }
        return found?.takeUnless { it.remote.bytes == null && (it.remote.isVideo || it.remote.isAudio) }
    }

    /** The content of a small file. */
    suspend fun read(url: String): ByteArray {
        val found = find(url, null) ?: throw IOException("Unsupported URL: a page")
        val target = File.createTempFile("small", ".tmp")
        try {
            val session = found.session
            if ((found.remote.bytes ?: 0) > SMALL_BYTES) throw IOException("Unsupported URL: too big")
            downloads.fetch(found.remote, callerOf(session?.cookiesPath, session?.userAgent, null), target, 0) {}
            return target.readBytes()
        } finally {
            target.delete()
        }
    }

    /** A bare link says nothing about what it leads to: the server is asked. */
    override suspend fun accepts(item: DownloadEntity): Boolean {
        if (item.formatId == Formats.FILE) return true
        if (item.title != item.url || item.isAudioOnly || VideoSource.fromUrl(item.url) != VideoSource.OTHER) return false
        val found = try {
            find(item.url, item.referer)
        } catch (_: IOException) {
            null // Whoever takes the link next will say what is wrong
        }
        return found?.let { known[item.id] = it } != null
    }

    override suspend fun prepare(item: DownloadEntity): Prepared {
        val found = known[item.id] ?: look(item)
        known[item.id] = found
        val file = found.remote
        return Prepared(
            title = file.title,
            totalBytes = file.bytes,
            streams = mapOf(Formats.FILE to file.bytes),
            note = PartNote(null, listOf(PartNote.Part(Formats.FILE, file.extension, file.bytes))).takeIf { file.isVideo || file.isAudio },
            kind = FoundKind(file.extension.ifEmpty { NO_EXTENSION }, file.isAudio),
        )
    }

    private suspend fun look(item: DownloadEntity): FoundFile {
        val found = if (item.cookiesPath == null) find(item.url, item.referer)
        else downloads.look(item.url, callerOf(item))?.let { FoundFile(it, SiteSession(item.cookiesPath, item.userAgent)) }
        return found ?: throw IOException("HTTP Error 410: this address now leads to a page")
    }

    override suspend fun download(item: DownloadEntity, prepared: Prepared, workDir: File, emit: (BackendEvent) -> Unit): File {
        var found = known.remove(item.id) ?: look(item)
        val name = "${Formats.FILE}.${found.remote.extension.ifEmpty { NO_EXTENSION }}"
        val finished = File(workDir, name)
        val target = File(workDir, name + PartNote.PART)
        if (finished.isFile && finished.length() == found.remote.bytes) return finished

        var restarted = false
        while (true) {
            val remote = found.remote
            val caller = found.session?.let { callerOf(it.cookiesPath, it.userAgent, item.referer) } ?: callerOf(item)
            try {
                logs.append(item.id, "file ${remote.name}, ${remote.bytes} bytes, ${if (remote.inParts) "in parts" else "in one go"}")
                downloads.fetch(remote, caller, target, settings.speedLimit()) { progress -> emit(progress.toEvent()) }
                break
            } catch (e: FileChangedException) {
                if (restarted) throw e
                restarted = true
                logs.append(item.id, "${e.message}: starting again")
                target.delete()
                val again = look(item)
                // The same file as before: this server announces parts but doesn't send them
                found = if (again.remote.version == remote.version && again.remote.bytes == remote.bytes) FoundFile(again.remote.copy(inParts = false), again.session) else again
            }
        }
        found.remote.checksum?.let { (algorithm, expected) ->
            emit(BackendEvent.PostProcessing)
            if (DirectDownload.sum(target, algorithm) != expected) {
                target.delete()
                throw IOException("Connection reset: the file arrived damaged")
            }
        }
        if (!target.renameTo(finished)) throw IOException("Cannot rename the finished file")
        return finished
    }

    private fun DirectDownload.Progress.toEvent() = BackendEvent.Progress(
        fraction = total?.takeIf { it > 0 }?.let { (done.toDouble() / it).toFloat() } ?: 0f,
        downloadedBytes = done, totalBytes = total, speedBytesPerSec = bytesPerSecond,
        etaSeconds = total?.let { all -> bytesPerSecond?.takeIf { it > 0 }?.let { (all - done) / it } },
    )

    private fun callerOf(item: DownloadEntity) = callerOf(item.cookiesPath, item.userAgent, item.referer)

    private fun callerOf(cookiesPath: String?, userAgent: String?, referer: String?) =
        Caller(userAgent, referer) { url -> cookiesPath?.let { cookiesFor(File(it), url) } }

    companion object {
        private const val NO_EXTENSION = "bin"
        private const val SMALL_BYTES = 32L shl 20

        /** What to send to [url] from a file in the format yt-dlp reads. */
        internal fun cookiesFor(file: File, url: String): String? {
            val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':').lowercase()
            val lines = try { file.readLines() } catch (_: IOException) { return null }
            return lines.mapNotNull { line ->
                val fields = line.removePrefix("#HttpOnly_").split('\t')
                if (fields.size != 7 || line.startsWith("# ")) return@mapNotNull null
                val domain = fields[0].removePrefix(".").lowercase()
                val reaches = host == domain || host.endsWith(".$domain")
                val safe = fields[3] != "TRUE" || url.startsWith("https://", ignoreCase = true)
                if (reaches && safe) "${fields[5]}=${fields[6]}" else null
            }.joinToString("; ").ifEmpty { null }
        }
    }
}
