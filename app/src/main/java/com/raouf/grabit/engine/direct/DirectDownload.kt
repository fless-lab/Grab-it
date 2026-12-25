package com.raouf.grabit.engine.direct

import com.raouf.grabit.engine.BootId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/** The server's file is no longer the one that was started. */
class FileChangedException : IOException("The file changed on the server")

/** Who is asking: some servers only answer the page the link comes from. */
data class Caller(val userAgent: String?, val referer: String?, val cookies: (String) -> String?)

/**
 * Fetches one file over several connections. What arrived is noted next to it, so that a later call goes on from there,
 * even after the app was killed or the phone lost power.
 */
class DirectDownload(
    private val client: OkHttpClient,
    private val boot: BootId,
    private val connections: Int = CONNECTIONS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Progress(val done: Long, val total: Long?, val bytesPerSecond: Long?)

    suspend fun look(url: String, caller: Caller): RemoteFile? = withContext(Dispatchers.IO) {
        execute(request(url, caller).header("Range", "bytes=0-0").build()) { response ->
            when {
                // An empty file, or a server that doesn't understand parts at all
                response.code == 416 -> execute(request(url, caller).build()) { fileFrom(url, it) }
                else -> fileFrom(url, response)
            }
        }
    }

    private fun fileFrom(asked: String, response: Response): RemoteFile? {
        if (!response.isSuccessful) throw httpError(response)
        return RemoteFile.from(asked, response.request.url.toString(), response.code) { response.header(it) }
    }

    /** Fills [target]. [limit] is in bytes per second, 0 for none. */
    suspend fun fetch(remote: RemoteFile, caller: Caller, target: File, limit: Long, onProgress: (Progress) -> Unit) = withContext(Dispatchers.IO) {
        val total = remote.bytes
        val throttle = Throttle(limit)
        if (total == null || !remote.inParts) return@withContext fetchWhole(remote, caller, target, throttle, onProgress)

        val journal = Journal(target, boot)
        val pieces = Pieces(total, journal.read(remote))
        // Before the first byte: a player must know at once that the file has holes
        journal.write(remote, pieces.done())
        RandomAccessFile(target, "rw").use { file ->
            try {
                fetchPieces(remote, caller, pieces, file.channel, journal, throttle, onProgress)
            } finally {
                // Also when stopped: the next start goes on from here
                if (target.exists()) journal.write(remote, pieces.done())
            }
            file.setLength(total)
        }
    }

    private suspend fun fetchPieces(
        remote: RemoteFile, caller: Caller, pieces: Pieces, channel: FileChannel, journal: Journal, throttle: Throttle, onProgress: (Progress) -> Unit,
    ) = coroutineScope {
        val total = remote.bytes!!
        val calls = ConcurrentHashMap.newKeySet<Call>()
        // Reading blocks: only closing the connections stops it at once
        val stopper = launch { try { awaitCancellation() } finally { calls.forEach { it.cancel() } } }
        val reporter = launch {
            val speed = Speed(now(), pieces.doneBytes)
            var round = 0
            while (true) {
                onProgress(Progress(pieces.doneBytes, total, speed.at(now(), pieces.doneBytes)))
                delay(REPORT_MS)
                round++
                if (round % NOTE_EVERY == 0) journal.write(remote, pieces.done())
                if (round % SYNC_EVERY == 0) journal.sync(remote, pieces.done(), channel)
            }
        }
        val count = (total / Pieces.SMALLEST).coerceIn(1, connections.toLong()).toInt()
        val problem = AtomicReference<IOException>()
        try {
            List(count) { launch { work(remote, caller, pieces, channel, throttle, calls)?.let(problem::set) } }.joinAll()
        } finally {
            reporter.cancel()
            stopper.cancel()
        }
        if (!pieces.complete) throw problem.get() ?: IOException("Connection reset before the end of the file")
        onProgress(Progress(total, total, null))
    }

    /** One connection. Returns why it gave up: the others may still finish without it. */
    private suspend fun work(
        remote: RemoteFile, caller: Caller, pieces: Pieces, channel: FileChannel, throttle: Throttle, calls: MutableSet<Call>,
    ): IOException? {
        var failures = 0
        while (true) {
            val piece = pieces.take() ?: return null
            val from = piece.at
            try {
                fetchPiece(remote, caller, pieces, piece, channel, throttle, calls)
                failures = 0
            } catch (e: FileChangedException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (piece.at > from) failures = 0
                failures++
                // Many servers only allow a few connections at once
                val refused = e is HttpException && e.code in refusals
                val giveUp = if (refused) failures > 1 else failures > RETRIES
                if (giveUp || (e is HttpException && !refused && e.code < 500)) return e
            } finally {
                pieces.release(piece)
            }
            if (failures > 0) delay(RETRY_MS shl (failures - 1).coerceAtMost(4))
        }
    }

    private suspend fun fetchPiece(
        remote: RemoteFile, caller: Caller, pieces: Pieces, piece: Pieces.Piece, channel: FileChannel, throttle: Throttle, calls: MutableSet<Call>,
    ) {
        val request = request(remote.url, caller).header("Range", "bytes=${piece.at}-${piece.end - 1}")
        remote.version?.let { request.header("If-Range", it) }
        val call = client.newCall(request.build())
        calls += call
        try {
            call.execute().use { response ->
                if (response.code == 200 || response.code == 416) throw FileChangedException()
                if (!response.isSuccessful) throw httpError(response)
                val range = response.header("Content-Range").orEmpty()
                if (range.substringAfterLast('/').trim().toLongOrNull().let { it != null && it != remote.bytes }) throw FileChangedException()
                if (range.substringAfter("bytes").trim().substringBefore('-').toLongOrNull() != piece.at) throw IOException("The server sent another part than the one asked for")
                val input = response.body!!.byteStream()
                val buffer = ByteArray(BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) {
                        if (piece.left > 0) throw IOException("Connection reset before the end of the part")
                        return
                    }
                    val wanted = pieces.wanted(piece, read)
                    val bytes = ByteBuffer.wrap(buffer, 0, wanted)
                    var at = piece.at
                    while (bytes.hasRemaining()) at += channel.write(bytes, at)
                    pieces.advance(piece, wanted)
                    if (piece.left == 0L) return
                    throttle.used(wanted)
                }
            }
        } finally {
            calls -= call
        }
    }

    /** From start to end over one connection: this server can't do better. */
    private suspend fun fetchWhole(
        remote: RemoteFile, caller: Caller, target: File, throttle: Throttle, onProgress: (Progress) -> Unit,
    ) = coroutineScope {
        val call = client.newCall(request(remote.url, caller).build())
        val stopper = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw httpError(response)
                val total = response.header("Content-Length")?.toLongOrNull() ?: remote.bytes
                val speed = Speed(now(), 0)
                var done = 0L
                var reported = 0L
                FileOutputStream(target).use { out ->
                    val input = response.body!!.byteStream()
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        if (now() - reported >= REPORT_MS) {
                            reported = now()
                            onProgress(Progress(done, total, speed.at(reported, done)))
                        }
                        throttle.used(read)
                    }
                }
                if (total != null && done != total) throw IOException("Connection reset before the end of the file")
                onProgress(Progress(done, done, null))
            }
        } catch (e: IOException) {
            ensureActive()
            throw e
        } finally {
            stopper.cancel()
        }
    }

    private fun request(url: String, caller: Caller) = Request.Builder().url(url).apply {
        // Compressed on the way, its size and its parts would no longer be those of the file
        header("Accept-Encoding", "identity")
        header("User-Agent", caller.userAgent ?: USER_AGENT)
        caller.referer?.let { header("Referer", it) }
        caller.cookies(url)?.let { header("Cookie", it) }
    }

    private suspend fun <T> execute(request: Request, read: suspend (Response) -> T): T = coroutineScope {
        val call = client.newCall(request)
        val stopper = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { read(it) }
        } catch (e: IOException) {
            ensureActive()
            throw e
        } finally {
            stopper.cancel()
        }
    }

    internal class HttpException(val code: Int, message: String) : IOException(message)

    private fun httpError(response: Response) = HttpException(response.code, "HTTP Error ${response.code}: ${response.message}")

    /** Keeps all connections together under a speed. */
    private inner class Throttle(private val limit: Long) {
        private val lock = Mutex()
        private var free = 0L

        suspend fun used(bytes: Int) {
            if (limit <= 0) return
            val wait = lock.withLock {
                val time = now()
                free = maxOf(free, time) + bytes * 1000L / limit
                free - time
            }
            if (wait > 0) delay(wait)
        }
    }

    /** Over the last few seconds. */
    private class Speed(start: Long, bytes: Long) {
        private val marks = ArrayDeque(listOf(start to bytes))

        fun at(time: Long, bytes: Long): Long? {
            marks += time to bytes
            while (marks.size > 2 && time - marks.first().first > SPEED_MS) marks.removeFirst()
            val (since, before) = marks.first()
            return if (time - since < 400) null else (bytes - before) * 1000 / (time - since)
        }
    }

    companion object {
        const val CONNECTIONS = 8
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private val refusals = setOf(403, 408, 425, 429, 503, 509)
        private const val BUFFER = 64 * 1024
        private const val RETRIES = 5
        private const val RETRY_MS = 1_000L
        private const val REPORT_MS = 500L
        private const val NOTE_EVERY = 2
        private const val SYNC_EVERY = 40
        private const val SPEED_MS = 5_000L

        /** The sum of [file] in lower-case hexadecimal. */
        suspend fun sum(file: File, algorithm: String): String = withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance(algorithm)
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
