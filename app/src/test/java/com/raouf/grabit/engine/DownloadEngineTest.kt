package com.raouf.grabit.engine

import com.raouf.grabit.engine.model.DownloadHours
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.raouf.grabit.data.db.AppDatabase
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.model.Clock
import com.raouf.grabit.engine.model.DrainResult
import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.FreeSpace
import com.raouf.grabit.engine.model.NewDownload
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadEngineTest {

    private class RecordingDao(private val real: DownloadDao) : DownloadDao by real {
        val statuses = mutableListOf<String>()
        val retryTimes = mutableListOf<Long>()
        var byteWrites = 0
        override suspend fun insert(entity: DownloadEntity): Long { statuses += entity.status; return real.insert(entity) }
        override suspend fun setStatus(id: Long, status: String, waitReason: String?, errorKind: String?, errorMessage: String?) {
            if (statuses.lastOrNull() != status) statuses += status
            real.setStatus(id, status, waitReason, errorKind, errorMessage)
        }
        override suspend fun markCompleted(id: Long, path: String, size: Long, time: Long) {
            statuses += "COMPLETED"
            real.markCompleted(id, path, size, time)
        }
        override suspend fun setNextRetryAt(id: Long, at: Long?) {
            at?.let { retryTimes += it }
            real.setNextRetryAt(id, at)
        }
        override suspend fun setBytes(id: Long, downloaded: Long, total: Long?, progress: Float) {
            byteWrites++
            real.setBytes(id, downloaded, total, progress)
        }
    }

    private class FakeBackend : DownloadBackend {
        var prepared = Prepared(totalBytes = 100)
        var body: suspend (DownloadEntity, File, (BackendEvent) -> Unit) -> Unit = { _, _, _ -> }
        val runs = mutableListOf<DownloadEntity>()
        val dirs = mutableListOf<File>()
        val live = mutableMapOf<Long, Int>()
        var maxLive = 0
        var maxPerId = 0
        var repairs = 0
        override suspend fun accepts(item: DownloadEntity) = item.url.startsWith("http")
        override suspend fun prepare(item: DownloadEntity) = prepared
        override suspend fun repair() { repairs++ }
        override suspend fun download(item: DownloadEntity, prepared: Prepared, workDir: File, emit: (BackendEvent) -> Unit): File {
            runs += item
            dirs += workDir
            live[item.id] = (live[item.id] ?: 0) + 1
            maxPerId = maxOf(maxPerId, live.getValue(item.id))
            maxLive = maxOf(maxLive, live.values.sum())
            try {
                body(item, workDir, emit)
            } finally {
                live[item.id] = live.getValue(item.id) - 1
            }
            return File(workDir, "${item.id}.mp4").apply { writeText("data") }
        }
    }

    private class FakeFinalizer : FileFinalizer {
        var result: FinalizeResult? = null
        var calls = 0
        override suspend fun finalize(
            id: Long, workFile: File, title: String, source: VideoSource, isAudioOnly: Boolean, onProgress: (Float) -> Unit,
        ): FinalizeResult { calls++; return result ?: FinalizeResult.Ok("/final/$id", workFile.length()) }
    }

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor { it.run() }
        .setTransactionExecutor { it.run() }
        .build()
    private val dao = RecordingDao(db.downloadDao())
    private val backend = FakeBackend()
    private val finalizer = FakeFinalizer()
    private val logs = DownloadLogStore(ctx)
    private val settings = FakeSettings()
    private val net = FakeConnectivity()
    private val finished = mutableListOf<String>()
    private var free = Long.MAX_VALUE / 4

    @After
    fun close() = db.close()

    private var boot = "1"

    private fun TestScope.engine() = DownloadEngine(
        dao, listOf(backend), finalizer, logs, settings, net,
        Clock { testScheduler.currentTime }, FreeSpace { free }, { finished += it.status }, PartialGuard({ boot }, EmptyCoroutineContext), ctx,
    )

    private fun request(n: Int = 1) =
        NewDownload("https://e.com/$n", "T", null, VideoSource.OTHER, "137", "Best", isAudioOnly = false)

    private suspend fun row(id: Long) = dao.getById(id)!!

    private fun progress(bytes: Long) = BackendEvent.Progress(bytes / 100f, bytes, 100, null, null)

    @Test
    fun happyPathReachesCompletedThroughAllStates() = runTest {
        backend.body = { _, _, emit -> emit(progress(100)); emit(BackendEvent.PostProcessing) }
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals(
            listOf("QUEUED", "EXTRACTING", "DOWNLOADING", "POST_PROCESSING", "FINALIZING", "COMPLETED"), dao.statuses,
        )
        assertEquals("/final/$id", row(id).filePath)
        assertFalse(backend.dirs.single().exists())
        assertTrue(engine.progress.value.isEmpty())
        assertEquals(listOf("COMPLETED"), finished)
    }

    @Test
    fun placeholderTitleIsReplacedButUserTitleKept() = runTest {
        backend.prepared = Prepared(title = "Real", thumbnail = "th")
        val engine = engine()
        val quick = engine.enqueue(request(1).copy(title = "https://e.com/1"))
        val named = engine.enqueue(request(2).copy(title = "Mine"))
        engine.drain()
        assertEquals("Real", row(quick).title)
        assertEquals("Mine", row(named).title)
    }

    @Test
    fun concurrentEnqueueNeverRunsSameIdTwice() = runTest {
        backend.body = { _, _, _ -> delay(1_000) }
        val engine = engine()
        val ids = (1..5).map { engine.enqueue(request(it)) }
        val first = async { engine.drain() }
        val second = async { engine.drain() }
        first.await()
        second.await()
        assertEquals(1, backend.maxPerId)
        assertEquals(3, backend.maxLive)
        assertEquals(5, backend.runs.size)
        ids.forEach { assertEquals("COMPLETED", row(it).status) }
    }

    @Test
    fun pauseIsWrittenBeforeTheDownloadStops() = runTest {
        var statusSeenAtStop: String? = null
        val stopped = CompletableDeferred<Unit>()
        backend.body = { item, _, _ ->
            try { awaitCancellation() } finally { statusSeenAtStop = db.openHelper.readableDatabase
                .query("SELECT status FROM downloads WHERE id=${item.id}").use { it.moveToFirst(); it.getString(0) }
                stopped.complete(Unit) }
        }
        val engine = engine()
        val id = engine.enqueue(request())
        val drain = async { engine.drain() }
        runCurrent()
        engine.pause(id)
        stopped.await()
        assertEquals(DrainResult.IDLE, drain.await())
        assertEquals("PAUSED", statusSeenAtStop)
        assertEquals("PAUSED", row(id).status)
        assertEquals(0, row(id).attempt)
    }

    @Test
    fun pauseThenResumeReusesWorkDirAndBytes() = runTest {
        var first = true
        backend.body = { _, dir, emit ->
            if (first) { first = false; File(dir, "part").writeText("x"); emit(progress(60)); awaitCancellation() }
        }
        val engine = engine()
        val id = engine.enqueue(request())
        val drain = async { engine.drain() }
        runCurrent()
        engine.pause(id)
        drain.await()
        assertEquals(60L, row(id).downloadedBytes)
        assertTrue(File(backend.dirs[0], "part").exists())

        engine.resume(id)
        engine.drain()
        assertEquals(backend.dirs[0], backend.dirs[1])
        assertEquals(60L, backend.runs[1].downloadedBytes)
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun offlineErrorWaitsForNetworkThenResumes() = runTest {
        var fail = true
        backend.body = { _, _, _ -> if (fail) { net.online = false; throw IOException("Connection reset by peer") } }
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals(DrainResult.WAITING_CONSTRAINT, engine.drain())
        assertEquals("WAITING", row(id).status)
        assertEquals("NETWORK", row(id).waitReason)
        assertEquals(0, row(id).attempt)

        assertEquals(DrainResult.WAITING_CONSTRAINT, engine.drain())
        net.online = true
        fail = false
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun networkErrorWhileOnlineBacksOffThenFails() = runTest {
        backend.body = { _, _, _ -> throw IOException("Read timed out") }
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals("FAILED", row(id).status)
        assertEquals(9, backend.runs.size)
    }

    @Test
    fun expiredRetriesWithBackoff() = runTest {
        backend.body = { _, _, _ -> throw IOException("HTTP Error 403: Forbidden") }
        val engine = engine()
        val id = engine.enqueue(request())
        engine.drain()
        assertEquals(listOf(5_000L, 35_000L, 155_000L), dao.retryTimes)
        assertEquals(ErrorKind.EXPIRED.name, row(id).errorKind)
    }

    @Test
    fun unknownErrorRetriesTwiceThenFails() = runTest {
        backend.body = { _, _, _ -> throw IOException("something weird") }
        val engine = engine()
        val id = engine.enqueue(request())
        engine.drain()
        assertEquals(3, backend.runs.size)
        assertEquals("FAILED", row(id).status)
        assertEquals("UNKNOWN", row(id).errorKind)
        assertEquals(listOf("FAILED"), finished)
        assertTrue("something weird" in logs.read(id))
    }

    @Test
    fun realProgressResetsAttempts() = runTest {
        var bytes = 0L
        backend.body = { _, _, emit ->
            if (backend.runs.size <= 6) {
                bytes += 5_000_000
                emit(BackendEvent.Progress(0.1f, bytes, null, null, null))
                throw IOException("something weird")
            }
        }
        val engine = engine()
        val id = engine.enqueue(request())
        engine.drain()
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun formatUnavailableFallsBackOnce() = runTest {
        backend.body = { item, _, _ -> if (item.formatId == "137") throw IOException("Requested format is not available") }
        val engine = engine()
        val id = engine.enqueue(request())
        engine.drain()
        assertEquals(listOf("137", "bv*+ba/b"), backend.runs.map { it.formatId })
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun outdatedEngineIsRepairedOnce() = runTest {
        backend.body = { _, _, _ -> throw IOException("Unsupported URL: x") }
        val engine = engine()
        val id = engine.enqueue(request())
        engine.drain()
        assertEquals(1, backend.repairs)
        assertEquals("FAILED", row(id).status)
    }

    @Test
    fun finalizeFailureKeepsWorkFileAndRetryDoesNotRedownload() = runTest {
        finalizer.result = FinalizeResult.Failed(ErrorKind.STORAGE, "folder gone")
        val engine = engine()
        val id = engine.enqueue(request())
        engine.drain()
        assertEquals("FAILED", row(id).status)
        assertEquals("STORAGE", row(id).errorKind)
        assertTrue(File(backend.dirs.single(), "$id.mp4").exists())

        finalizer.result = null
        engine.retry(id)
        engine.drain()
        assertEquals("COMPLETED", row(id).status)
        assertNull(row(id).errorKind)
        assertEquals(1, backend.runs.size)
    }

    @Test
    fun cancelDeletesRowAndWorkDir() = runTest {
        backend.body = { _, _, _ -> awaitCancellation() }
        val engine = engine()
        val id = engine.enqueue(request())
        val drain = async { engine.drain() }
        runCurrent()
        engine.cancel(id)
        assertEquals(DrainResult.IDLE, drain.await())
        assertNull(dao.getById(id))
        assertFalse(backend.dirs.single().exists())
    }

    @Test
    fun stopAllForSystemRequeues() = runTest {
        backend.body = { _, _, _ -> awaitCancellation() }
        val engine = engine()
        val ids = (1..2).map { engine.enqueue(request(it)) }
        val drain = async { engine.drain() }
        runCurrent()
        engine.stopAllForSystem()
        assertEquals(DrainResult.STOPPED, drain.await())
        ids.forEach { assertEquals("QUEUED", row(it).status) }
        assertEquals(2, backend.runs.size)
    }

    @Test
    fun hostCancellationRequeues() = runTest {
        backend.body = { _, _, _ -> awaitCancellation() }
        val engine = engine()
        val id = engine.enqueue(request())
        val drain = async { engine.drain() }
        runCurrent()
        drain.cancel()
        drain.join()
        assertEquals("QUEUED", row(id).status)
    }

    @Test
    fun wifiOnlyOnMeteredWaitsWifi() = runTest {
        settings.wifi = true
        net.unmetered = false
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals(DrainResult.WAITING_CONSTRAINT, engine.drain())
        assertEquals("WIFI", row(id).waitReason)
        assertTrue(backend.runs.isEmpty())
    }

    @Test
    fun insufficientSpaceWaitsStorage() = runTest {
        backend.prepared = Prepared(totalBytes = 5_000_000_000)
        free = 1_000_000_000
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals(DrainResult.WAITING_CONSTRAINT, engine.drain())
        assertEquals("STORAGE", row(id).waitReason)
        assertTrue(backend.runs.isEmpty())
        free = 20_000_000_000
        assertEquals(DrainResult.IDLE, engine.drain())
    }

    @Test
    fun progressIsThrottledInDatabase() = runTest {
        backend.body = { _, _, emit -> repeat(100) { emit(progress(it.toLong())); delay(10) } }
        val engine = engine()
        val id = engine.enqueue(request())
        engine.drain()
        // One write for the known size, one when the download ends.
        assertTrue("${dao.byteWrites}", dao.byteWrites <= 3)
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun leavingWifiInWifiOnlyModeStopsUsingMobileData() = runTest {
        settings.wifi = true
        backend.body = { _, _, _ -> if (backend.runs.size == 1) awaitCancellation() }
        val engine = engine()
        val id = engine.enqueue(request())
        val drain = async { engine.drain() }
        runCurrent()
        net.unmetered = false
        engine.onConditionsChanged()
        assertEquals(DrainResult.WAITING_CONSTRAINT, drain.await())
        assertEquals("WIFI", row(id).waitReason)

        net.unmetered = true
        engine.onConditionsChanged()
        assertEquals("QUEUED", row(id).status)
        engine.drain()
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun unpluggingStopsDownloadsThatOnlyRunWhileCharging() = runTest {
        settings.charging = true
        backend.body = { _, _, _ -> if (backend.runs.size == 1) awaitCancellation() }
        val engine = engine()
        val id = engine.enqueue(request())
        val drain = async { engine.drain() }
        runCurrent()
        net.pluggedIn = false
        engine.onConditionsChanged()
        assertEquals(DrainResult.WAITING_CONSTRAINT, drain.await())
        assertEquals("CHARGING", row(id).waitReason)
        assertTrue(engine.heldByRules())

        net.pluggedIn = true
        assertFalse(engine.heldByRules())
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun outsideTheChosenHoursEverythingWaits() = runTest {
        val now = java.time.Instant.ofEpochMilli(testScheduler.currentTime).atZone(java.time.ZoneId.systemDefault()).run { hour * 60 + minute }
        settings.hours = DownloadHours((now + 60) % 1440, (now + 120) % 1440)
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals("HOURS", row(id).waitReason)
        engine.resume(id)
        assertEquals(DrainResult.WAITING_CONSTRAINT, engine.drain())
        assertEquals(0, backend.runs.size)
        settings.hours = DownloadHours(now, (now + 60) % 1440)
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun downloadsLeftInTheQueueAlsoRespectTheRules() = runTest {
        val engine = engine()
        val id = engine.enqueue(request())
        settings.wifi = true
        net.unmetered = false
        assertEquals(DrainResult.WAITING_CONSTRAINT, engine.drain())
        assertEquals(0, backend.runs.size)
        assertEquals("WIFI", row(id).waitReason)
    }

    @Test
    fun aNewSpeedLimitStartsTheTransferAgain() = runTest {
        backend.body = { _, _, emit -> emit(progress(10)); if (backend.runs.size == 1) awaitCancellation() }
        val engine = engine()
        val id = engine.enqueue(request())
        val drain = async { engine.drain() }
        runCurrent()
        engine.onSpeedLimitChanged()
        assertEquals(DrainResult.IDLE, drain.await())
        assertEquals(2, backend.runs.size)
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun hoursCanGoPastMidnight() {
        val night = DownloadHours(23 * 60, 7 * 60)
        assertTrue(23 * 60 in night)
        assertTrue(3 * 60 in night)
        assertFalse(7 * 60 in night)
        assertFalse(12 * 60 in night)
        val day = DownloadHours(9 * 60, 17 * 60)
        assertTrue(9 * 60 in day)
        assertFalse(17 * 60 in day)
        assertTrue(5 in DownloadHours(60, 60))
    }

    @Test
    fun linkAddedOfflineWaitsThenStartsByItself() = runTest {
        net.online = false
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals("WAITING", row(id).status)
        assertEquals("NETWORK", row(id).waitReason)
        net.online = true
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun systemStopBecauseOfNetworkLossSaysWaiting() = runTest {
        settings.max = 1
        backend.body = { _, _, _ -> awaitCancellation() }
        val engine = engine()
        val ids = (1..2).map { engine.enqueue(request(it)) }
        val drain = async { engine.drain() }
        runCurrent()
        // The system may know before the connectivity check does.
        engine.stopAllForSystem(networkLost = true)
        assertEquals(DrainResult.STOPPED, drain.await())
        ids.forEach { assertEquals("NETWORK", row(it).waitReason) }
    }

    @Test
    fun powerCutDoesNotLeaveDamagedBytesInTheFile() = runTest {
        val engine = engine()
        val id = engine.enqueue(request())
        backend.body = { _, dir, _ -> File(dir, "v.mp4.part").writeText("good"); awaitCancellation() }
        val drain = async { engine.drain() }
        runCurrent()
        engine.stopAllForSystem()
        drain.await()
        File(backend.dirs.last(), "v.mp4.part").appendText("damaged")
        boot = "2"
        var resumedFrom = ""
        backend.body = { _, dir, _ -> resumedFrom = File(dir, "v.mp4.part").readText() }
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals("good", resumedFrom)
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun longDownloadsAreCheckpointedWhileRunning() = runTest {
        val engine = engine()
        engine.enqueue(request())
        backend.body = { _, dir, _ -> File(dir, "v.mp4.part").writeText("12345"); awaitCancellation() }
        val drain = async { engine.drain() }
        advanceTimeBy(10_001)
        assertTrue(File(backend.dirs.last(), ".synced").readText().contains("v.mp4.part\t5"))
        engine.stopAllForSystem()
        drain.await()
    }

    @Test
    fun emptyResultMarkerDownloadsAgainInsteadOfFailingForever() = runTest {
        val engine = engine()
        val id = engine.enqueue(request())
        File(DownloadEngine.workRoot(ctx), "$id").apply { mkdirs() }.let { File(it, ".result").writeText("") }
        engine.drain()
        assertEquals(1, backend.runs.size)
        assertEquals("COMPLETED", row(id).status)
    }

    @Test
    fun fullDiskWaitsForSpaceEvenWhenMarkersCannotBeWritten() = runTest {
        backend.body = { _, dir, _ ->
            File(dir, ".attempt").mkdir()
            throw java.io.IOException("write failed: No space left on device")
        }
        val engine = engine()
        val id = engine.enqueue(request())
        assertEquals(DrainResult.WAITING_CONSTRAINT, engine.drain())
        assertEquals("STORAGE", row(id).waitReason)
    }

    @Test
    fun retryPlannedFarAheadByAClockChangeRunsNow() = runTest {
        val engine = engine()
        val id = engine.enqueue(request())
        dao.setNextRetryAt(id, 100_000_000L)
        assertEquals(DrainResult.IDLE, engine.drain())
        assertEquals(0L, testScheduler.currentTime)
        assertEquals("COMPLETED", row(id).status)
    }
}
