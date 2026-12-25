package com.raouf.grabit.engine

import com.raouf.grabit.engine.torrent.TorrentEngine
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.raouf.grabit.data.db.AppDatabase
import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.domain.model.VideoSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReconcilerTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
    private val dao = db.downloadDao()
    private val logs = DownloadLogStore(ctx)
    private val present = mutableSetOf<String>()
    private val access = object : FileAccess {
        override fun size(location: String) = if (location in present) 1L else null
        override fun delete(location: String) = present.remove(location)
    }
    private var finalized: File? = null
    private val finalizer = object : FileFinalizer {
        override suspend fun finalize(
            id: Long, workFile: File, title: String, source: VideoSource, isAudioOnly: Boolean, onProgress: (Float) -> Unit,
        ): FinalizeResult { finalized = workFile; return FinalizeResult.Ok("/done", workFile.length()) }
    }
    private val engine =
        DownloadEngine(dao, emptyList(), finalizer, logs, FakeSettings(), FakeConnectivity(), { 0 }, { Long.MAX_VALUE / 4 }, {}, PartialGuard({ "1" }), ctx)
    private val reconciler = Reconciler(dao, engine, access, logs, TorrentEngine(File(ctx.cacheDir, "torrents"), { "1" }), ctx)

    @After
    fun close() = db.close()

    private suspend fun insert(status: String, path: String? = null, bytes: Long = 0) = dao.insert(
        DownloadEntity(
            url = "https://e.com", title = "T", thumbnail = null, source = "OTHER", status = status,
            filePath = path, downloadedBytes = bytes, progress = 0.4f,
        ),
    )

    private fun workDir(name: Any) = File(DownloadEngine.workRoot(ctx), "$name").apply { mkdirs() }

    @Test
    fun interruptedRowsAreRequeuedWithTheirBytes() = runBlocking {
        val ids = listOf("EXTRACTING", "DOWNLOADING", "POST_PROCESSING", "FINALIZING").map { insert(it, bytes = 42) }
        val paused = insert("PAUSED")
        assertEquals(4, reconciler.reconcile())
        ids.forEach {
            val row = dao.getById(it)!!
            assertEquals("QUEUED", row.status)
            assertEquals(42L, row.downloadedBytes)
            assertEquals(0.4f, row.progress, 0f)
        }
        assertEquals("PAUSED", dao.getById(paused)!!.status)
    }

    @Test
    fun finalizingWithPartialCopyIsRedone() = runBlocking {
        val id = insert("FINALIZING")
        val dir = workDir(id)
        val file = File(dir, "$id.mp4").apply { writeText("full") }
        File(dir, ".result").writeText(file.name)
        reconciler.reconcile()
        engine.drain()
        assertEquals(file, finalized)
        assertEquals("COMPLETED", dao.getById(id)!!.status)
        assertEquals(4L, dao.getById(id)!!.fileSize)
    }

    @Test
    fun sizesVersionOneDidNotNoteAreFilledIn() = runBlocking {
        present += "/there"
        val old = insert("COMPLETED", "/there")
        dao.setFileSize(old, 0)
        val gone = insert("COMPLETED", "/gone")
        reconciler.reconcile()
        assertEquals(1L, dao.getById(old)!!.fileSize)
        assertFalse(dao.getById(old)!!.fileMissing)
        assertEquals(null, dao.getById(gone)!!.fileSize)
        assertTrue(dao.getById(gone)!!.fileMissing)
    }

    @Test
    fun completedWithMissingFileIsFlaggedAndUnflagged() = runBlocking {
        present += "/there"
        val ok = insert("COMPLETED", "/there")
        val gone = insert("COMPLETED", "/gone")
        reconciler.reconcile()
        assertFalse(dao.getById(ok)!!.fileMissing)
        assertTrue(dao.getById(gone)!!.fileMissing)
        present += "/gone"
        reconciler.reconcile()
        assertFalse(dao.getById(gone)!!.fileMissing)
    }

    @Test
    fun onlyOrphansAreDeleted() = runBlocking {
        val paused = insert("PAUSED")
        val kept = workDir(paused)
        val orphan = workDir(9999)
        logs.append(paused, "a"); logs.flush(paused)
        logs.append(9999, "b"); logs.flush(9999)
        reconciler.reconcile()
        assertTrue(kept.exists())
        assertFalse(orphan.exists())
        assertEquals("a", logs.read(paused))
        assertEquals("", logs.read(9999))
    }
}
