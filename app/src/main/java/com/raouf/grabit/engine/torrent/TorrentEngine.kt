package com.raouf.grabit.engine.torrent

import com.raouf.grabit.engine.BootId
import com.raouf.grabit.engine.PartNote
import com.raouf.grabit.engine.direct.Journal
import com.raouf.grabit.engine.direct.Span
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.ErrorCode
import org.libtorrent4j.FileStorage
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.SaveResumeDataFailedAlert
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.bitfield
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.int_bitfield_map
import org.libtorrent4j.swig.int_string_map
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.load_torrent_limits
import org.libtorrent4j.swig.settings_pack.bool_types
import org.libtorrent4j.swig.settings_pack.int_types
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

open class NoSourcesException(message: String = "Nobody shares this torrent right now") : IOException(message)

/** Not even the common directory of torrents answers: schools, companies and some operators block them. */
class TorrentsBlockedException : NoSourcesException("This network blocks torrents")

/** [path] is the one inside the torrent; [index] never changes. */
data class TorrentFile(val index: Int, val path: String, val bytes: Long) {
    val name: String get() = path.substringAfterLast('/')
    val extension: String get() = name.substringAfterLast('.', "").lowercase().takeIf { it.length in 1..8 && it.all(Char::isLetterOrDigit) } ?: "bin"
    val title: String get() = name.substringBeforeLast('.').ifBlank { name }
}

/** [link] finds the torrent again, whatever it was opened from. */
data class Torrent(val link: String, val key: String, val name: String, val files: List<TorrentFile>)

data class TorrentProgress(val done: Long, val total: Long, val bytesPerSecond: Long?)

/**
 * The torrents being fetched, file by file. Nothing runs, listens or sends when no file is asked for. Each torrent has
 * a folder in [root]: its description and what is there of it in [STATE], and every file under its number.
 */
class TorrentEngine(
    private val root: File,
    private val boot: BootId,
    private val uploadLimit: suspend () -> Long = { 0L },
    private val tune: (SettingsPack) -> Unit = {},
    private val lingerMs: Long = 15_000,
) {
    private class Active(val key: String, @Volatile var handle: TorrentHandle) {
        var users = 0

        /** Numbers of the files being fetched. */
        val wanted: MutableSet<Int> = ConcurrentHashMap.newKeySet()
        @Volatile var speedLimit = 0L

        /** Some pieces were taken for present from a note, and not looked at since. */
        var trusting = false

        fun ask() {
            handle.setDownloadLimit(speedLimit.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
            wanted.forEach { handle.filePriority(it, Priority.DEFAULT) }
        }

        var closing: Job? = null
        @Volatile var saved: CompletableDeferred<ByteArray?>? = null
    }

    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = ConcurrentHashMap<String, Active>()
    private var session: SessionManager? = null
    private var stopping: Job? = null

    private fun dir(key: String) = File(root, key)
    private fun state(key: String) = File(dir(key), STATE)
    private fun fileDir(key: String, index: Int) = File(dir(key), "$DATA/$index")

    /** Where a file of the torrent [key] grows, for playing it meanwhile. */
    fun folderOf(key: String, index: Int): File = fileDir(key, index)

    /** Keeps the content of a .torrent file and says what is in it. */
    suspend fun keep(content: ByteArray): Torrent = withContext(Dispatchers.IO) {
        root.mkdirs()
        val temp = File.createTempFile("new", ".tmp", root)
        try {
            temp.writeBytes(content)
            val problem = error_code()
            val params = libtorrent.load_torrent_file(temp.path, problem, load_torrent_limits())
            if (problem.value() != 0) throw IOException("Unsupported URL: not a torrent (${problem.message()})")
            val link = libtorrent.make_magnet_uri(params)
            val key = torrentKey(link) ?: throw IOException("Unsupported URL: a torrent without a name of its own")
            lock.withLock { if (describe(link, key) == null) write(key, bytesOf(params)) }
            describe(link, key) ?: throw IOException("Unsupported URL: an empty torrent")
        } finally {
            temp.delete()
        }
    }

    /** What is in the torrent of a magnet link: asked to those who share it, unless it is already known. */
    suspend fun open(magnet: String, timeoutMs: Long = DESCRIPTION_MS): Torrent = withContext(Dispatchers.IO) {
        val link = canonical(magnet)
        val key = torrentKey(link) ?: throw IOException("Unsupported URL: not a torrent link")
        describe(link, key)?.let { return@withContext it }
        val torrent = acquire(link, key)
        try {
            withTimeoutOrNull(timeoutMs) {
                while (!torrent.handle.status().hasMetadata()) delay(POLL_MS)
                save(torrent)
            } ?: throw noSources(torrent)
        } finally {
            // Added again when a file is asked for, with the names given to its files here
            withContext(NonCancellable) { release(torrent, gently = false) }
        }
        describe(link, key) ?: throw NoSourcesException()
    }

    /** Returns the complete, verified file; the caller takes it away. */
    suspend fun fetch(link: String, index: Int, inOrder: Boolean, speedLimit: Long, onProgress: (TorrentProgress) -> Unit): File =
        withContext(Dispatchers.IO) {
            val about = open(link)
            val file = about.files.find { it.index == index } ?: throw IOException("Unsupported URL: no such file in this torrent")
            val torrent = acquire(about.link, about.key, file, speedLimit)
            var complete = false
            try {
                follow(torrent, about.link, file, inOrder, onProgress)
                File(fileDir(about.key, index), TAKEN).apply { parentFile?.mkdirs() }.writeText("")
                complete = true
            } finally {
                withContext(NonCancellable) { release(torrent, gently = complete, index) }
            }
            partOf(about.key, file)
        }

    private suspend fun follow(torrent: Active, link: String, file: TorrentFile, inOrder: Boolean, onProgress: (TorrentProgress) -> Unit) {
        val storage = torrent.handle.torrentFile().files()
        val pieceBytes = storage.pieceLength().toLong()
        val start = storage.fileOffset(file.index)
        val pieces = (start / pieceBytes).toInt()..((start + file.bytes - 1) / pieceBytes).toInt()
        val part = partOf(torrent.key, file)
        val marks = ArrayDeque<Pair<Long, Long>>()
        var movedAt = now()
        var savedAt = now()
        var forgottenAt = now()
        var before = -1L
        var round = 0
        var recovered = false

        // Under the lock: another file of the same torrent may open it anew meanwhile
        suspend fun round(): Boolean = lock.withLock {
            val handle = torrent.handle
            val status = handle.status(TorrentHandle.QUERY_PIECES)
            if (status.errorCode().isError) {
                val problem = status.errorCode().message
                if (recovered) {
                    handle.swig().clear_error()
                    throw IOException(problem)
                }
                recovered = true
                session?.let { reopen(torrent, it, link) }
                return@withLock false
            }
            val here = status.pieces()
            fun has(piece: Int) = piece < here.size() && here.getBit(piece)
            val missing = pieces.count { !has(it) }
            val done = if (missing == 0) file.bytes else (handle.fileProgress().getOrNull(file.index) ?: 0L).coerceIn(0, file.bytes)

            val time = now()
            marks += time to done
            while (marks.size > 2 && time - marks.first().first > SPEED_MS) marks.removeFirst()
            val (since, first) = marks.first()
            onProgress(TorrentProgress(done, file.bytes, if (time - since < POLL_MS) null else ((done - first) * 1000 / (time - since)).coerceAtLeast(0)))
            if (inOrder && round % 2 == 0 && part.isFile) Journal.publish(part, spansOf(pieces, pieceBytes, start, file.bytes, ::has))
            if (missing == 0) {
                val session = session
                if (torrent.trusting && session != null) {
                    // After an interruption, nothing is handed over before all of it was read again
                    reopen(torrent, session, link)
                    return@withLock false
                }
                save(torrent)
                return@withLock true
            }

            if (inOrder) {
                val speed = if (time > since) (done - first) * 1000 / (time - since) else 0
                rank(handle, pieces, pieceBytes, file.bytes, speed, ::has)
            }
            if (done > before) { before = done; movedAt = time }
            // The library sometimes stops calling sources it knows, for good
            if (status.numPeers() > 0 || status.connectCandidates() > 0 || status.listPeers() == 0) forgottenAt = maxOf(forgottenAt, time)
            else if (time - forgottenAt > FORGOTTEN_MS) {
                forgottenAt = time + FORGOTTEN_MS * 10
                session?.let { reopen(torrent, it, link, trusting = true) }
                return@withLock false
            }
            if (time - movedAt > if (status.numPeers() == 0) ALONE_MS else STALLED_MS) throw noSources(torrent)
            if (time - savedAt > SAVE_MS) { savedAt = time; save(torrent) }
            round++
            false
        }
        while (!round()) delay(POLL_MS)
    }

    /**
     * What is played next comes first, then the end of the file, where many films keep their table of contents, then
     * what follows. The library's own way of going in order leaves too many holes to play.
     */
    private fun rank(handle: TorrentHandle, pieces: IntRange, pieceBytes: Long, bytes: Long, speed: Long, has: (Int) -> Boolean) {
        val now = handle.piecePriorities()
        fun put(piece: Int, priority: Priority) { if (now.getOrNull(piece) != priority) handle.piecePriority(piece, priority) }
        val ends = (minOf(END_BYTES, bytes / 50) / pieceBytes).toInt() + 1
        val soon = (NEXT_BYTES / pieceBytes).toInt().coerceAtLeast(2)
        val then = (NEXT_BYTES * 4 / pieceBytes).toInt().coerceAtLeast(2)
        val later = (maxOf(NEXT_BYTES * 16, speed * 10) / pieceBytes).toInt().coerceAtLeast(4)
        val end = (maxOf(pieces.first, pieces.last - ends + 1)..pieces.last).filterNot(has)
        end.forEach { put(it, Priority.SIX) }
        pieces.asSequence().filterNot(has).take(soon + then + later).forEachIndexed { i, piece ->
            put(piece, if (i < soon) Priority.TOP_PRIORITY else if (i < soon + then || piece in end) Priority.SIX else Priority.FIVE)
        }
    }

    /**
     * A finished file is taken away while the torrent still counts its pieces as there. Asked for again, it would come
     * back full of holes: from then on, the torrent looks at what is really there.
     */
    private fun wasTaken(key: String, index: Int): Boolean {
        fun taken(dir: File) = File(dir, TAKEN).isFile && dir.listFiles().orEmpty().none { it.name.endsWith(PartNote.PART) }
        if (!taken(fileDir(key, index))) return false
        File(dir(key), BOOT).delete()
        File(dir(key), DATA).listFiles().orEmpty().filter(::taken).forEach { File(it, TAKEN).delete() }
        return true
    }

    /** Unless [trusting] what it says to have, everything is looked at again. */
    private suspend fun reopen(torrent: Active, session: SessionManager, link: String, trusting: Boolean = false) {
        val old = torrent.handle
        old.pause()
        save(torrent)
        SessionHandle(session.swig()).removeTorrent(old)
        withTimeoutOrNull(2_000) { while (old.isValid) delay(20) }
        if (!trusting) File(dir(torrent.key), BOOT).delete()
        torrent.handle = add(session, link, torrent.key, torrent.wanted)
        torrent.trusting = trusting
        torrent.ask()
    }

    /** What is being looked at must have its full length: the end of a shorter file is taken for a failing disk. */
    private fun prepareToCheck(key: String, files: List<TorrentFile>) {
        File(dir(key), DATA).listFiles().orEmpty().filter { it.name.endsWith(".parts") }.forEach { it.delete() }
        files.map { partOf(key, it) to it.bytes }.filter { (part, bytes) -> part.isFile && part.length() != bytes }
            .forEach { (part, bytes) -> RandomAccessFile(part, "rw").use { it.setLength(bytes) } }
    }

    /** [file] is null to only know what the torrent holds. */
    private fun noSources(torrent: Active): NoSourcesException {
        val session = session
        val nobody = session != null && session.isDhtRunning && session.dhtNodes() == 0L && torrent.handle.status().listPeers() == 0
        return if (nobody) TorrentsBlockedException() else NoSourcesException()
    }

    private suspend fun acquire(link: String, key: String, file: TorrentFile? = null, speedLimit: Long = 0): Active = lock.withLock {
        stopping?.cancel()
        val again = file != null && wasTaken(key, file.index)
        val session = running()
        val known = active[key]
        val noted = known == null && File(dir(key), BOOT).isFile && (saved(key)?._have_pieces?.count() ?: 0) > 0
        val torrent = known ?: Active(key, add(session, link, key, setOfNotNull(file?.index))).also {
            active[key] = it
            it.trusting = noted
        }
        torrent.closing?.cancel()
        torrent.users++
        if (file != null) {
            torrent.wanted += file.index
            torrent.speedLimit = speedLimit
            if (again && known != null) reopen(torrent, session, link) else torrent.ask()
        }
        torrent
    }

    /** [gently]: another file of the same torrent is likely to be asked for next, and its sources stay connected. */
    private suspend fun release(torrent: Active, gently: Boolean, index: Int? = null) {
        lock.withLock {
            torrent.users--
            if (index != null) {
                torrent.wanted -= index
                torrent.handle.filePriority(index, Priority.IGNORE)
            }
        }
        if (!gently) close(torrent, stopNow = true)
        else torrent.closing = scope.launch {
            delay(lingerMs)
            withContext(NonCancellable) { close(torrent, stopNow = false) }
        }
    }

    private suspend fun close(torrent: Active, stopNow: Boolean): Unit = lock.withLock {
        if (torrent.users > 0 || active[torrent.key] !== torrent) return
        torrent.handle.pause()
        save(torrent)
        active -= torrent.key
        session?.let { SessionHandle(it.swig()).removeTorrent(torrent.handle) }
        if (active.isNotEmpty()) return
        if (stopNow) stop() else stopping = scope.launch {
            delay(lingerMs)
            lock.withLock { if (active.isEmpty()) stop() }
        }
    }

    private suspend fun running(): SessionManager {
        val upload = uploadLimit().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        session?.let { return it.apply { uploadRateLimit(upload) } }
        val known = File(root, NETWORK).takeIf { it.isFile }?.readBytes()
        val params = if (known == null) SessionParams() else SessionParams(known)
        // The other way of writing takes over the signals the Android runtime needs for itself, and crashes the app
        params.setPosixDiskIO()
        params.settings = params.settings.apply {
            connectionsLimit(150)
            uploadRateLimit(upload)
            setBoolean(bool_types.announce_to_all_trackers.swigValue(), true)
            setBoolean(bool_types.announce_to_all_tiers.swigValue(), true)
            setInteger(int_types.connection_speed.swigValue(), 40)
            setInteger(int_types.torrent_connect_boost.swigValue(), 50)
            // Between two files nothing is wanted and everyone hangs up; they are called back at once for the next one
            setInteger(int_types.min_reconnect_time.swigValue(), 3)
            setInteger(int_types.stop_tracker_timeout.swigValue(), 1)
            tune(this)
        }
        return SessionManager(false).apply {
            addListener(Saving())
            start(params)
        }.also { session = it }
    }

    private fun stop() {
        val old = session ?: return
        session = null
        // The addresses found on the network make the next start quick
        old.saveState()?.let { bytes -> replace(File(root, NETWORK), bytes) }
        old.stop()
    }

    private fun add(session: SessionManager, link: String, key: String, wanted: Set<Int>): TorrentHandle {
        // After the phone started again, what had been written may not have reached the disk: every piece is
        // checked, and only the description is trusted
        val started = File(dir(key), BOOT)
        val sameBoot = started.isFile && started.readText() == boot.get()
        val params = saved(key) ?: parse(link)
        // Sources with everything aren't kept in the note; those the link names are worth asking again
        if (params.peers.isEmpty()) params.peers = parse(link).peers
        if (!sameBoot) {
            params._have_pieces = bitfield()
            params._verified_pieces = bitfield()
            params._unfinished_pieces = int_bitfield_map()
            // Before anything else happens: killed from here on, the app must not find the old note
            if (state(key).isFile) write(key, bytesOf(params))
        }
        val data = File(dir(key), DATA).apply { mkdirs() }
        params.save_path = data.path
        val info = params.ti_ptr()
        val wrapped = AddTorrentParams(params)
        val known = info != null && info.is_valid
        if (known) {
            val storage = TorrentInfo(info).files()
            if (!sameBoot) prepareToCheck(key, filesIn(storage))
            params.set_renamed_files(int_string_map().apply { filesIn(storage).forEach { put(it.index, "${it.index}/${partName(it)}") } })
            // A torrent nothing is wanted of sends its sources away. But what an earlier file left of this one is only
            // brought into it when it starts being wanted.
            wrapped.filePriorities(Array(storage.numFiles()) { if (!sameBoot && it in wanted) Priority.DEFAULT else Priority.IGNORE })
        }
        params.flags = params.flags.or_(TorrentFlags.DEFAULT_DONT_DOWNLOAD)
            .and_(TorrentFlags.PAUSED.inv()).and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.DUPLICATE_IS_ERROR.inv())
        val problem = ErrorCode(error_code())
        val handle = SessionHandle(session.swig()).addTorrent(wrapped, problem)
        if (problem.isError) throw IOException(problem.message)
        started.writeText(boot.get())
        return handle
    }

    /** Waits until what was received is written, with a note of it. */
    private suspend fun save(torrent: Active) {
        val answer = CompletableDeferred<ByteArray?>().also { torrent.saved = it }
        torrent.handle.saveResumeData(TorrentHandle.FLUSH_DISK_CACHE.or_(TorrentHandle.SAVE_INFO_DICT))
        withTimeoutOrNull(SAVE_WAIT_MS) { answer.await() }?.let { write(torrent.key, it) }
    }

    private inner class Saving : AlertListener {
        override fun types() = intArrayOf(AlertType.SAVE_RESUME_DATA.swig(), AlertType.SAVE_RESUME_DATA_FAILED.swig())

        override fun alert(alert: Alert<*>) {
            when (alert) {
                is SaveResumeDataAlert -> answer(alert.handle(), bytesOf(alert.params().swig()))
                is SaveResumeDataFailedAlert -> answer(alert.handle(), null)
            }
        }

        private fun answer(handle: TorrentHandle, bytes: ByteArray?) {
            active.values.find { it.handle == handle }?.saved?.complete(bytes)
        }
    }

    private fun write(key: String, bytes: ByteArray) {
        dir(key).mkdirs()
        replace(state(key), bytes)
    }

    private fun replace(file: File, bytes: ByteArray) {
        try {
            val temp = File(file.path + ".tmp")
            temp.writeBytes(bytes)
            temp.renameTo(file)
        } catch (_: IOException) {
            // A full disk: the previous one stays valid
        }
    }

    private fun saved(key: String): add_torrent_params? {
        val bytes = state(key).takeIf { it.isFile }?.readBytes() ?: return null
        val problem = error_code()
        return libtorrent.read_resume_data_ex(Vectors.bytes2byte_vector(bytes), problem).takeIf { problem.value() == 0 }
    }

    private fun parse(link: String): add_torrent_params {
        val problem = error_code()
        // The library only reads the addresses in a link when they are written plainly
        val plain = link.replace(encodedPeer) { it.value.replace("%3A", ":", ignoreCase = true).replace("%5B", "[", ignoreCase = true).replace("%5D", "]", ignoreCase = true) }
        val params = libtorrent.parse_magnet_uri(plain, problem)
        if (problem.value() != 0) throw IOException("Unsupported URL: not a torrent link")
        return params
    }

    /** The same torrent always gets the same link, however its magnet was written. */
    private fun canonical(magnet: String): String = libtorrent.make_magnet_uri(parse(magnet))

    private fun bytesOf(params: add_torrent_params) = Vectors.byte_vector2bytes(libtorrent.write_resume_data_buf_ex(params))

    private fun describe(link: String, key: String): Torrent? {
        val params = saved(key) ?: return null
        val info = params.ti_ptr()?.takeIf { it.is_valid }
        val torrent = info?.let { Torrent(link, key, it.name(), filesIn(TorrentInfo(it).files())) }
        params.delete() // What was read above lives in it: not before
        return torrent
    }

    private fun filesIn(storage: FileStorage): List<TorrentFile> = (0 until storage.numFiles())
        .filter { !storage.padFileAt(it) && storage.fileSize(it) > 0 }
        .map { TorrentFile(it, storage.filePath(it).replace('\\', '/').substringAfter('/', storage.filePath(it)), storage.fileSize(it)) }

    private fun partName(file: TorrentFile) = "file.${file.extension}${PartNote.PART}"
    private fun partOf(key: String, file: TorrentFile) = File(fileDir(key, file.index), partName(file))

    /** Removes what no download needs any more. A description just read may be about to be used. */
    suspend fun tidy(inUse: Set<String>) = withContext(Dispatchers.IO) {
        lock.withLock {
            root.listFiles().orEmpty().filter { it.isDirectory && it.name !in inUse && !active.containsKey(it.name) }.forEach { dir ->
                File(dir, BOOT).delete() // Nothing it says to have is to be believed any more
                File(dir, DATA).deleteRecursively()
                if (System.currentTimeMillis() - File(dir, STATE).lastModified() > KEPT_MS) dir.deleteRecursively()
            }
        }
    }

    private fun now() = System.nanoTime() / 1_000_000

    companion object {
        private val encodedPeer = Regex("x\\.pe=[^&]*", RegexOption.IGNORE_CASE)
        private const val STATE = "state"
        private const val DATA = "data"
        private const val BOOT = "boot"
        private const val TAKEN = "taken"
        private const val NETWORK = "network"
        private const val POLL_MS = 500L
        private const val SPEED_MS = 5_000L
        private const val SAVE_MS = 5_000L
        private const val SAVE_WAIT_MS = 10_000L
        private const val FORGOTTEN_MS = 5_000L
        private const val ALONE_MS = 180_000L
        private const val STALLED_MS = 600_000L
        private const val DESCRIPTION_MS = 90_000L
        private const val KEPT_MS = 24 * 3_600_000L
        private const val NEXT_BYTES = 512L shl 10
        private const val END_BYTES = 8L shl 20

        /** The parts of a file its pieces give, the first and the last being shared with its neighbours. */
        internal fun spansOf(pieces: IntRange, pieceBytes: Long, start: Long, bytes: Long, has: (Int) -> Boolean): List<Span> {
            val spans = mutableListOf<Span>()
            for (piece in pieces) {
                if (!has(piece)) continue
                val from = (piece * pieceBytes - start).coerceAtLeast(0)
                val to = ((piece + 1) * pieceBytes - start).coerceAtMost(bytes)
                if (spans.lastOrNull()?.end == from) spans[spans.lastIndex] = Span(spans.last().start, to) else spans += Span(from, to)
            }
            return spans
        }
    }
}
