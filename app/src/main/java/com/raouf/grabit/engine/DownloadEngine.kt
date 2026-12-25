package com.raouf.grabit.engine

import java.time.Instant
import java.time.ZoneId
import android.content.Context
import android.util.Log
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.model.Clock
import com.raouf.grabit.engine.model.PhoneState
import com.raouf.grabit.engine.model.DownloadOutcomes
import com.raouf.grabit.engine.model.DrainResult
import com.raouf.grabit.engine.model.EngineSettings
import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.FreeSpace
import com.raouf.grabit.engine.model.LiveProgress
import com.raouf.grabit.engine.model.NewDownload
import com.raouf.grabit.engine.model.RetryDecision
import com.raouf.grabit.engine.model.WaitReason
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

sealed interface FinalizeResult {
    data class Ok(val location: String, val size: Long) : FinalizeResult
    data class Failed(val kind: ErrorKind, val message: String) : FinalizeResult
}

interface FileFinalizer {
    /** Copies [workFile] to its final place. Must leave no partial copy behind on failure or cancellation. */
    suspend fun finalize(
        id: Long,
        workFile: File,
        title: String,
        source: VideoSource,
        isAudioOnly: Boolean,
        onProgress: (Float) -> Unit,
    ): FinalizeResult
}

/** Sole owner of download state. Every status is written to the database before the matching action happens. */
@Singleton
class DownloadEngine @Inject constructor(
    private val dao: DownloadDao,
    private val backends: List<@JvmSuppressWildcards DownloadBackend>,
    private val finalizer: FileFinalizer,
    private val logs: DownloadLogStore,
    private val settings: EngineSettings,
    private val phone: PhoneState,
    private val clock: Clock,
    private val freeSpace: FreeSpace,
    private val outcomes: DownloadOutcomes,
    private val guard: PartialGuard,
    @ApplicationContext private val ctx: Context,
) {
    private val stateLock = Mutex()
    private val drainLock = Mutex()
    private val running = mutableMapOf<Long, Job>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var stopRequested = false

    private val _progress = MutableStateFlow<Map<Long, LiveProgress>>(emptyMap())
    val progress: StateFlow<Map<Long, LiveProgress>> = _progress.asStateFlow()

    fun progressOf(id: Long): Flow<LiveProgress?> = progress.map { it[id] }.distinctUntilChanged()

    suspend fun enqueue(req: NewDownload): Long {
        val id = dao.insert(req.toEntity())
        holdIfBlocked()
        wake.trySend(Unit)
        return id
    }

    suspend fun enqueueAll(requests: List<NewDownload>): List<Long> {
        val ids = dao.insertAll(requests.map { it.toEntity() })
        holdIfBlocked()
        wake.trySend(Unit)
        return ids
    }

    private fun NewDownload.toEntity() = DownloadEntity(
        url = url, title = title, thumbnail = thumbnail, source = source.name,
        status = DownloadStatus.QUEUED.name, isAudioOnly = isAudioOnly, quality = quality,
        formatId = formatId, createdAt = clock.now(), playlistId = playlistId,
        playlistTitle = playlistTitle, subLangs = subLangs, cookiesPath = cookiesPath,
        userAgent = userAgent, isHidden = isHidden, referer = referer,
    )

    suspend fun pause(id: Long) {
        val job = stateLock.withLock {
            val row = dao.getById(id) ?: return
            if (row.status !in unfinished) return
            dao.setStatus(id, DownloadStatus.PAUSED.name, null, null, null)
            running[id]?.also { it.cancel() }
        }
        job?.join()
    }

    suspend fun resume(id: Long) = requeue(id, resetAttempts = false)

    /** Also retries a failed copy: a finished work file is never downloaded again. */
    suspend fun retry(id: Long) = requeue(id, resetAttempts = true)

    suspend fun cancel(id: Long) {
        val job = stateLock.withLock {
            val row = dao.getById(id)
            if (row?.status == DownloadStatus.COMPLETED.name) return
            dao.delete(id)
            running[id]?.also { it.cancel() }
        }
        job?.join()
        workDir(id).deleteRecursively()
        logs.delete(id)
    }

    /**
     * The host is being stopped by the system: active downloads go back to the queue, keeping their bytes.
     * [networkLost] is what the system reports, sometimes before [phone] notices.
     */
    suspend fun stopAllForSystem(networkLost: Boolean = false) {
        stopRequested = true
        val jobs = stateLock.withLock { running.values.toList().onEach { it.cancel() } }
        jobs.joinAll()
        holdIfBlocked(if (networkLost) WaitReason.NETWORK else null)
        wake.trySend(Unit)
    }

    /** Requeues rows left active by a dead process, keeping their files. Returns how many changed. */
    suspend fun requeueInterrupted(): Int = stateLock.withLock {
        val interrupted = dao.getByStatuses(active.toList()).filter { it.id !in running }
        interrupted.forEach { dao.setStatus(it.id, DownloadStatus.QUEUED.name, null, null, null) }
        interrupted.size
    }

    /** Starts what the network and the user's rules now allow, and stops what they no longer do. */
    suspend fun onConditionsChanged() {
        val reason = blockingReason()
        if (reason == null) {
            releaseSatisfiedWaits()
            return
        }
        // Offline, running downloads get a chance to survive a short cut; the user's own rules apply now.
        if (reason != WaitReason.NETWORK) {
            stateLock.withLock { running.values.toList().onEach { it.cancel() } }.joinAll()
        }
        holdIfBlocked()
    }

    /** Running transfers start again where they were: the limit is given to them at the start. */
    suspend fun onSpeedLimitChanged() {
        stateLock.withLock {
            running.filterKeys { dao.getById(it)?.status == DownloadStatus.DOWNLOADING.name }.values.toList().onEach { it.cancel() }
        }.joinAll()
        wake.trySend(Unit)
    }

    /** True when there is nothing to do before the charger or the chosen hours. */
    suspend fun heldByRules(): Boolean =
        blockingReason() in rules && dao.getByStatuses(active.toList() + DownloadStatus.QUEUED.name).isEmpty()

    /** Queued downloads that are not allowed now say so instead of looking stuck in the queue. */
    private suspend fun holdIfBlocked(reported: WaitReason? = null) {
        val reason = blockingReason() ?: reported ?: return
        stateLock.withLock {
            dao.getQueued()
                .filter { it.id !in running && finishedWorkFile(workDir(it.id)) == null }
                .forEach { dao.setStatus(it.id, DownloadStatus.WAITING.name, reason.name, null, null) }
        }
    }

    /** Runs downloads until nothing is left to do now. */
    suspend fun drain(): DrainResult = drainLock.withLock {
        stopRequested = false
        releaseSatisfiedWaits()
        holdIfBlocked()
        var releasedAt = clock.now()
        supervisorScope {
            while (true) {
                if (stopRequested) return@supervisorScope DrainResult.STOPPED
                val limit = settings.maxConcurrent()
                val now = clock.now()
                if (now - releasedAt >= RELEASE_INTERVAL_MS) {
                    releasedAt = now
                    releaseSatisfiedWaits()
                }
                val nextRetryAt = stateLock.withLock {
                    val queued = dao.getQueued().filter { it.id !in running }
                    val (due, later) = queued.partition { row ->
                        // Further away than any delay we set: the phone's clock was moved back.
                        row.nextRetryAt.let { it == null || it <= now || it - now > MAX_RETRY_DELAY_MS }
                    }
                    due.take((limit - running.size).coerceAtLeast(0)).forEach { running[it.id] = start(it.id) }
                    if (running.isEmpty() && later.isEmpty()) return@supervisorScope idleResult()
                    later.minOfOrNull { it.nextRetryAt ?: 0L }
                }
                // Nothing announces freed space, so it is checked now and then.
                val recheckAt = (releasedAt + RELEASE_INTERVAL_MS)
                    .takeIf { dao.getByStatuses(listOf(DownloadStatus.WAITING.name)).isNotEmpty() }
                val next = listOfNotNull(nextRetryAt, recheckAt).minOrNull()
                if (next == null) wake.receive()
                else withTimeoutOrNull((next - now).coerceAtLeast(1)) { wake.receive() }
            }
            @Suppress("UNREACHABLE_CODE")
            DrainResult.IDLE
        }
    }

    // ATOMIC: the cleanup in process() must run even if the job is cancelled before it starts.
    @OptIn(DelicateCoroutinesApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun CoroutineScope.start(id: Long): Job = launch(start = CoroutineStart.ATOMIC) { process(id) }

    private suspend fun process(id: Long) {
        try {
            runDownload(id)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { transition(id, DownloadStatus.QUEUED) }
            throw e
        } catch (e: Exception) {
            logs.append(id, "ERROR ${e.message ?: e}")
            try {
                handleFailure(id, e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // For example a database that cannot be written on a full disk. The next start requeues the row.
                Log.e(TAG, "Couldn't record the failure of download $id", e)
            }
        } finally {
            withContext(NonCancellable) {
                stateLock.withLock { running.remove(id) }
                _progress.update { it - id }
                logs.flush(id)
                wake.trySend(Unit)
            }
        }
    }

    private suspend fun runDownload(id: Long) {
        val row = dao.getById(id) ?: return
        val dir = workDir(id)
        val workFile = finishedWorkFile(dir) ?: fetch(row, dir) ?: return

        if (!transition(id, DownloadStatus.FINALIZING)) return
        val current = dao.getById(id) ?: return
        val result = finalizer.finalize(id, workFile, current.title, sourceOf(current), current.isAudioOnly) { fraction ->
            _progress.update { it + (id to LiveProgress(id, fraction, workFile.length(), workFile.length(), null, null)) }
        }
        when (result) {
            is FinalizeResult.Ok -> withContext(NonCancellable) {
                stateLock.withLock {
                    dao.setStatus(id, DownloadStatus.FINALIZING.name, null, null, null)
                    dao.markCompleted(id, result.location, result.size, clock.now())
                }
                dir.deleteRecursively()
                dao.getById(id)?.let { outcomes.onFinished(it) }
            }
            is FinalizeResult.Failed -> {
                logs.append(id, "ERROR ${result.message}")
                fail(id, result.kind, result.message)
            }
        }
    }

    /** Downloads into [dir]; null when the download has to wait or was stopped. */
    private suspend fun fetch(row: DownloadEntity, dir: File): File? {
        val id = row.id
        blockingReason()?.let { reason ->
            transition(id, DownloadStatus.WAITING, wait = reason)
            return null
        }
        if (!transition(id, DownloadStatus.EXTRACTING)) return null
        dir.mkdirs()
        guard.restore(dir)
        guard.begin(dir)
        dao.setWorkDir(id, dir.path)

        val backend = backendFor(row)
        val prepared = backend.prepare(row)
        if (row.title.isBlank() || row.title == row.url) {
            dao.setInfo(id, prepared.title ?: row.title, row.thumbnail ?: prepared.thumbnail)
        }
        prepared.kind?.let { dao.setKind(id, Formats.FILE, it.extension.uppercase(), it.isAudio) }
        prepared.note?.let { withContext(Dispatchers.IO) { it.write(dir) } }
        prepared.totalBytes?.let { dao.setBytes(id, row.downloadedBytes, it, row.progress) }
        if (!hasRoom(id, prepared.totalBytes)) {
            transition(id, DownloadStatus.WAITING, wait = WaitReason.STORAGE)
            return null
        }
        if (!transition(id, DownloadStatus.DOWNLOADING)) return null

        val file = download(backend, row, prepared, dir)
        // The marker is trusted after a power cut, so the bytes must be on disk before it exists.
        withContext(Dispatchers.IO) { FileOutputStream(file, true).use { it.fd.sync() } }
        withContext(Dispatchers.IO) {
            val temp = File(dir, "$RESULT_MARKER.tmp")
            FileOutputStream(temp).use { it.write(file.relativeTo(dir).path.toByteArray()); it.fd.sync() }
            if (!temp.renameTo(File(dir, RESULT_MARKER))) throw IOException("Couldn't record the finished file")
        }
        return file
    }

    private suspend fun download(backend: DownloadBackend, row: DownloadEntity, prepared: Prepared, dir: File): File {
        val events = Channel<BackendEvent>(Channel.UNLIMITED)
        // Set at the source: a failure cancels the consumer below before it has read every event.
        val last = AtomicReference<BackendEvent.Progress?>(null)
        try {
            return coroutineScope {
                val checkpoints = launch {
                    var seconds = 0
                    while (true) {
                        delay(1_000)
                        guard.track(dir)
                        if (++seconds % CHECKPOINT_SECONDS == 0) guard.checkpoint(dir, live = true)
                    }
                }
                launch {
                    var shownAt = Long.MIN_VALUE / 2
                    var savedAt = clock.now()
                    var postProcessing = false
                    for (event in events) when (event) {
                        is BackendEvent.Progress -> {
                            val now = clock.now()
                            if (now - shownAt >= UI_INTERVAL_MS) {
                                shownAt = now
                                _progress.update { it + (row.id to event.toLive(row.id)) }
                            }
                            if (now - savedAt >= DB_INTERVAL_MS) {
                                savedAt = now
                                save(row.id, event)
                            }
                        }
                        BackendEvent.PostProcessing -> if (!postProcessing) {
                            postProcessing = true
                            transition(row.id, DownloadStatus.POST_PROCESSING)
                        }
                    }
                }
                try {
                    backend.download(row, prepared, dir) { event ->
                        if (event is BackendEvent.Progress) last.set(event)
                        events.trySend(event)
                    }
                } finally {
                    checkpoints.cancel()
                    events.close()
                }
            }
        } finally {
            withContext(NonCancellable) {
                last.get()?.let { save(row.id, it) }
                guard.checkpoint(dir, live = false)
            }
        }
    }

    private suspend fun handleFailure(id: Long, error: Exception) {
        val row = dao.getById(id) ?: return
        val kind = ErrorClassifier.classify(error.message, error)
        if (row.downloadedBytes - startBytes(row) >= PROGRESS_RESETS_ATTEMPTS_BYTES) dao.resetAttempt(id)
        val attempt = (dao.getById(id)?.attempt ?: return) + 1

        val decision = if (kind == ErrorKind.NETWORK && phone.isOnline()) {
            onlineNetworkBackoff(attempt)
        } else {
            ErrorPolicy.decide(kind, attempt)
        }
        if (decision !is RetryDecision.WaitFor && decision != RetryDecision.RetryAfterEngineUpdate) dao.incrementAttempt(id)
        try {
            File(workDir(id), ATTEMPT_MARKER).run { if (parentFile?.isDirectory == true) writeText("${row.downloadedBytes}") }
        } catch (_: IOException) {
            // A full disk. Only used to count attempts.
        }

        when (decision) {
            is RetryDecision.RetryAfter -> {
                decision.fallbackFormat?.let { dao.setFormatId(id, it) }
                transition(id, DownloadStatus.QUEUED, retryAt = clock.now() + decision.delayMs)
            }
            RetryDecision.RetryAfterEngineUpdate -> {
                var repaired = true
                try {
                    // Another download can hold the engine for a long time: that is not a failed attempt.
                    repaired = withTimeoutOrNull(REPAIR_TIMEOUT_MS) { backendFor(row).repair() } != null
                } catch (e: CancellationException) {
                    withContext(NonCancellable) { transition(id, DownloadStatus.QUEUED) }
                    throw e
                } catch (e: Exception) {
                    logs.append(id, "ERROR engine repair failed: ${e.message}")
                }
                if (repaired) dao.incrementAttempt(id)
                transition(id, DownloadStatus.QUEUED, retryAt = if (repaired) null else clock.now() + REPAIR_TIMEOUT_MS)
            }
            is RetryDecision.WaitFor -> transition(id, DownloadStatus.WAITING, wait = decision.reason)
            RetryDecision.Fail -> fail(id, kind, error.message)
        }
    }

    private suspend fun fail(id: Long, kind: ErrorKind, message: String?) {
        if (transition(id, DownloadStatus.FAILED, errorKind = kind, message = message)) {
            dao.getById(id)?.let { outcomes.onFinished(it) }
        }
    }

    private fun onlineNetworkBackoff(attempt: Int): RetryDecision =
        if (attempt > ONLINE_NETWORK_TRIES) RetryDecision.Fail
        else RetryDecision.RetryAfter((5_000L shl (attempt - 1)).coerceAtMost(MAX_RETRY_DELAY_MS))

    /** Bytes already there when the previous attempt failed, so that only new progress resets the attempt count. */
    private fun startBytes(row: DownloadEntity): Long =
        File(workDir(row.id), ATTEMPT_MARKER).takeIf { it.isFile }?.readText()?.toLongOrNull() ?: 0L

    private suspend fun requeue(id: Long, resetAttempts: Boolean) {
        stateLock.withLock {
            val row = dao.getById(id) ?: return
            if (row.status !in stopped) return
            if (resetAttempts) dao.resetAttempt(id)
            dao.setNextRetryAt(id, null)
            dao.setStatus(id, DownloadStatus.QUEUED.name, null, null, null)
        }
        holdIfBlocked()
        wake.trySend(Unit)
    }

    /** Applies a status unless the user already stopped this download. */
    private suspend fun transition(
        id: Long,
        to: DownloadStatus,
        wait: WaitReason? = null,
        errorKind: ErrorKind? = null,
        message: String? = null,
        retryAt: Long? = null,
    ): Boolean = stateLock.withLock {
        val from = dao.getById(id)?.status
        if (from != DownloadStatus.QUEUED.name && from !in active) return false
        dao.setNextRetryAt(id, retryAt)
        dao.setStatus(id, to.name, wait?.name, errorKind?.name, message)
        true
    }

    private suspend fun releaseSatisfiedWaits() {
        val blocking = blockingReason()
        dao.getByStatuses(listOf(DownloadStatus.WAITING.name)).forEach { row ->
            val released = when (row.waitReason) {
                WaitReason.STORAGE.name ->
                    hasRoom(row.id, row.totalBytes) && (blocking == null || finishedWorkFile(workDir(row.id)) != null)
                else -> blocking == null
            }
            if (released) requeue(row.id, resetAttempts = false)
        }
    }

    private suspend fun blockingReason(): WaitReason? = when {
        !phone.isOnline() -> WaitReason.NETWORK
        settings.wifiOnly() && !phone.isUnmetered() -> WaitReason.WIFI
        settings.chargingOnly() && !phone.isPluggedIn() -> WaitReason.CHARGING
        settings.hours()?.contains(minuteOfDay()) == false -> WaitReason.HOURS
        else -> null
    }

    private fun minuteOfDay(): Int = Instant.ofEpochMilli(clock.now()).atZone(ZoneId.systemDefault()).run { hour * 60 + minute }

    // The merged file exists next to its source streams for a while, so the full size is needed on top of what remains.
    // What the other running downloads still have to write is not free either.
    private suspend fun hasRoom(id: Long, total: Long?): Boolean {
        val reserved = _progress.value.values.filter { it.id != id }
            .sumOf { ((it.totalBytes ?: 0L) - it.downloadedBytes).coerceAtLeast(0) }
        val available = freeSpace.bytes() - reserved
        if (total == null) return available >= MIN_FREE_BYTES
        val row = dao.getById(id)
        val present = if (row != null && Formats.torrentFile(row.formatId) != null) row.downloadedBytes // They grow in their own folder
        else workDir(id).walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return available >= (total - present).coerceAtLeast(0) + total
    }

    private suspend fun idleResult(): DrainResult =
        if (dao.getByStatuses(listOf(DownloadStatus.WAITING.name)).isEmpty()) DrainResult.IDLE
        else DrainResult.WAITING_CONSTRAINT

    private suspend fun save(id: Long, p: BackendEvent.Progress) =
        dao.setBytes(id, p.downloadedBytes, p.totalBytes, p.fraction)

    private suspend fun backendFor(row: DownloadEntity): DownloadBackend =
        backends.firstOrNull { it.accepts(row) } ?: throw IllegalArgumentException("Unsupported URL: ${row.url}")

    private fun sourceOf(row: DownloadEntity): VideoSource =
        VideoSource.entries.firstOrNull { it.name == row.source } ?: VideoSource.OTHER

    private fun workDir(id: Long) = File(workRoot(ctx), "$id")

    private fun finishedWorkFile(dir: File): File? =
        File(dir, RESULT_MARKER).takeIf { it.isFile }?.readText()
            ?.takeIf { it.isNotBlank() }?.let { File(dir, it) }?.takeIf { it.isFile }

    private fun BackendEvent.Progress.toLive(id: Long) =
        LiveProgress(id, fraction, downloadedBytes, totalBytes, speedBytesPerSec, etaSeconds)

    companion object {
        /** App-private but never purged by the system, unlike cacheDir. */
        fun workRoot(ctx: Context) = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "downloads")

        private const val RESULT_MARKER = ".result"
        private const val ATTEMPT_MARKER = ".attempt"
        private const val UI_INTERVAL_MS = 250L
        private const val CHECKPOINT_SECONDS = 10
        private const val TAG = "DownloadEngine"
        private const val RELEASE_INTERVAL_MS = 30_000L
        private const val MAX_RETRY_DELAY_MS = 300_000L
        private const val DB_INTERVAL_MS = 2_000L
        private const val REPAIR_TIMEOUT_MS = 60_000L
        private const val ONLINE_NETWORK_TRIES = 8
        private const val MIN_FREE_BYTES = 200L * 1024 * 1024
        private const val PROGRESS_RESETS_ATTEMPTS_BYTES = 1024L * 1024

        private val active = setOf(
            DownloadStatus.EXTRACTING.name, DownloadStatus.DOWNLOADING.name,
            DownloadStatus.POST_PROCESSING.name, DownloadStatus.FINALIZING.name,
        )
        private val unfinished = active + DownloadStatus.QUEUED.name + DownloadStatus.WAITING.name
        private val rules = setOf(WaitReason.CHARGING, WaitReason.HOURS)
        private val stopped = setOf(DownloadStatus.PAUSED.name, DownloadStatus.WAITING.name, DownloadStatus.FAILED.name)
    }
}
