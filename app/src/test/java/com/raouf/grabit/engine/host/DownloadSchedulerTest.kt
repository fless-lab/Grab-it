package com.raouf.grabit.engine.host

import com.raouf.grabit.engine.torrent.TorrentEngine
import com.raouf.grabit.Words
import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.raouf.grabit.data.db.AppDatabase
import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.AndroidFileAccess
import com.raouf.grabit.engine.BackendEvent
import com.raouf.grabit.engine.DownloadBackend
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.DownloadLogStore
import com.raouf.grabit.engine.EngineGate
import com.raouf.grabit.engine.FakeConnectivity
import com.raouf.grabit.engine.FakeSettings
import com.raouf.grabit.engine.FakeUpdater
import com.raouf.grabit.engine.FileFinalizer
import com.raouf.grabit.engine.FinalizeResult
import com.raouf.grabit.engine.Prepared
import com.raouf.grabit.engine.PartialGuard
import com.raouf.grabit.engine.Reconciler
import com.raouf.grabit.engine.model.DrainResult
import com.raouf.grabit.engine.model.NewDownload
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadSchedulerTest {

    private val ctx = ApplicationProvider.getApplicationContext<Application>().also(Words::start)
    private val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
    private val dao = db.downloadDao()
    private val net = FakeConnectivity()
    private val settings = FakeSettings()
    private val logs = DownloadLogStore(ctx)
    private val notifications = EngineNotifications(ctx, dao)
    private var body: suspend () -> Unit = {}
    private val backend = object : DownloadBackend {
        override suspend fun accepts(item: DownloadEntity) = true
        override suspend fun prepare(item: DownloadEntity) = Prepared()
        override suspend fun download(item: DownloadEntity, prepared: Prepared, workDir: File, emit: (BackendEvent) -> Unit): File {
            body()
            return File(workDir, "f.mp4").apply { writeText("x") }
        }
    }
    private val finalizer = object : FileFinalizer {
        override suspend fun finalize(
            id: Long, workFile: File, title: String, source: VideoSource, isAudioOnly: Boolean, onProgress: (Float) -> Unit,
        ): FinalizeResult = FinalizeResult.Ok("/done", 1)
    }
    private val engine = DownloadEngine(
        dao, listOf(backend), finalizer, logs, settings, net, { 0 }, { Long.MAX_VALUE / 4 }, notifications, PartialGuard({ "1" }), ctx,
    )
    private val host = EngineHost(
        EngineGate(FakeUpdater(), settings) { 0 }, Reconciler(dao, engine, AndroidFileAccess(ctx), logs, TorrentEngine(File(ctx.cacheDir, "torrents"), { "1" }), ctx),
        engine, dao, net, notifications,
    )
    private val scheduler = DownloadScheduler(ctx, dao, engine, host, settings, notifications, net)
    private val jobs get() = ctx.getSystemService(JobScheduler::class.java).allPendingJobs

    @After
    fun close() {
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 34)
        db.close()
    }

    private suspend fun enqueue() =
        engine.enqueue(NewDownload("https://e.com", "T", null, VideoSource.OTHER, "137", "Best", false))

    @Test
    fun jobWaitsForTheChargerOnlyWhenUnplugged() = runBlocking {
        settings.charging = true
        enqueue()
        scheduler.kick()
        assertFalse(jobs.single().isRequireCharging)
        net.pluggedIn = false
        scheduler.onRulesChanged()
        assertTrue(jobs.single().isRequireCharging)
    }

    @Test
    fun nothingToDoStartsNothing() = runBlocking {
        scheduler.kick()
        assertTrue(jobs.isEmpty())
    }

    @Test
    @Suppress("DEPRECATION")
    fun android14UsesOnePersistedUserInitiatedJob() = runBlocking {
        enqueue()
        scheduler.kick()
        scheduler.kick()
        val job = jobs.single()
        assertEquals(DownloadScheduler.JOB_ID, job.id)
        assertTrue(job.isUserInitiated)
        assertTrue(job.isPersisted)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job.networkType)

        settings.wifi = true
        scheduler.onRulesChanged()
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, jobs.single().networkType)
    }

    @Test
    fun olderAndroidUsesTheForegroundService() = runBlocking {
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 33)
        enqueue()
        scheduler.kick()
        assertTrue(jobs.isEmpty())
        assertEquals(DownloadForegroundService::class.java.name, shadowOf(ctx).nextStartedService.component!!.className)
    }

    @Test
    fun runningHostPicksUpNewDownloadsWithoutRestart() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        body = { started.complete(Unit); release.await() }
        enqueue()
        val run = async { host.run() }
        withTimeout(5_000) { started.await() }
        val second = enqueue()
        scheduler.kick()
        assertTrue(jobs.isEmpty())
        release.complete(Unit)
        assertEquals(DrainResult.IDLE, withTimeout(10_000) { run.await() })
        assertEquals("COMPLETED", dao.getById(second)!!.status)
        assertFalse(host.isRunning)
        assertNull(shadowOf(ctx).nextStartedService)
    }

    @Test
    fun networkReturnRestartsWaitingDownloadsInTheSameHost() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        body = { started.complete(Unit); release.await() }
        enqueue()
        val waiting = dao.insert(
            DownloadEntity(
                url = "https://e.com/2", title = "W", thumbnail = null, source = "OTHER", status = "WAITING",
                waitReason = "NETWORK", formatId = "1",
            ),
        )
        net.online = false
        // Online again only after the first drain step has seen the network as down.
        val run = async { host.run() }
        withTimeout(5_000) { while (dao.getByStatuses(listOf("WAITING")).size < 2) kotlinx.coroutines.delay(20) }
        assertEquals(DrainResult.WAITING_CONSTRAINT, withTimeout(5_000) { run.await() })
        net.online = true
        release.complete(Unit)
        assertEquals(DrainResult.IDLE, withTimeout(10_000) { host.run() })
        assertEquals("COMPLETED", dao.getById(waiting)!!.status)
    }
}
