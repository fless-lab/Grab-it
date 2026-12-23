package com.raouf.grabit.engine

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.raouf.grabit.data.db.DownloadEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaBackendTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeRunner : YtDlpRunner {
        var output = ""
        var lines = emptyList<String>()
        var error: IOException? = null
        var args = emptyList<String>()
        override suspend fun run(processId: String, args: List<String>, onLine: (String) -> Unit): String {
            this.args = args
            lines.forEach(onLine)
            error?.let { throw it }
            return output
        }
        override fun kill(processId: String) = true
        override fun killHelpers(dir: File) = Unit
    }

    private val runner = FakeRunner()
    private val logs = DownloadLogStore(ApplicationProvider.getApplicationContext<Context>())
    private val infos = MediaInfoStore(ApplicationProvider.getApplicationContext<Context>())
    private val gate = EngineGate(FakeUpdater(), FakeSettings()) { 0 }
    private val backend = MediaBackend(runner, gate, logs, FakeSettings(), { null }, infos)
    private val item = DownloadEntity(
        id = 5, url = "https://e.com/v", title = "t", thumbnail = null, source = "OTHER", status = "QUEUED",
        formatId = Formats.COMPAT_DEFAULT,
    )

    @Before
    fun init() = runTest { gate.init() }

    @Test
    fun oneAnalysisServesTheWholeDownload() = runTest {
        runner.output = """{"title":"A","format_id":"18"}"""
        backend.prepare(item)
        assertTrue(item.url in runner.args)
        val out = tmp.newFile("5.mp4")
        runner.lines = listOf("GRABIT_FILE|${out.path}")
        backend.download(item, Prepared(), tmp.root) {}
        assertTrue("--load-info-json" in runner.args)
        assertFalse(item.url in runner.args)
    }

    @Test
    fun failedDownloadStartsOverFromThePage() = runTest {
        infos.save(item.url, com.google.gson.JsonParser.parseString("""{"title":"A"}""").asJsonObject)
        runner.error = IOException("HTTP Error 403")
        runCatching { backend.download(item, Prepared(), tmp.root) {} }
        assertTrue("--load-info-json" in runner.args)
        runCatching { backend.prepare(item) }
        assertTrue(item.url in runner.args)
    }

    @Test
    fun rememberedAnalysisIsNotUsedForAccountsListsOrLater() = runTest {
        infos.save(item.url, com.google.gson.JsonParser.parseString("""{"title":"A"}""").asJsonObject)
        runner.output = """{"title":"A","format_id":"18"}"""
        backend.prepare(item.copy(userAgent = "ua"))
        assertTrue(item.url in runner.args)
        infos.fresh(item.url)!!.setLastModified(System.currentTimeMillis() - 2 * 60 * 60 * 1000L)
        assertEquals(null, infos.fresh(item.url))
        infos.save(item.url, com.google.gson.JsonParser.parseString("""{"entries":[]}""").asJsonObject)
        assertEquals(null, infos.fresh(item.url))
    }

    @Test
    fun prepareReadsStreamsInOrder() = runTest {
        runner.output = """WARNING: noise
            {"title":"T","thumbnail":"th","requested_formats":[
            {"format_id":"137","filesize":900},{"format_id":"140","filesize":null,"filesize_approx":100.7}]}"""
        val prepared = backend.prepare(item)
        assertEquals("T", prepared.title)
        assertEquals(listOf("137" to 900L, "140" to 100L), prepared.streams.toList())
        assertEquals(1000L, prepared.totalBytes)
    }

    @Test
    fun prepareHandlesSingleStreamAndMultiItemPosts() = runTest {
        runner.output = """{"title":"A","format_id":"18"}"""
        assertEquals(mapOf("18" to null), backend.prepare(item).streams)
        runner.output = """{"title":"post","entries":[{"title":"first","format_id":"1","filesize":5}]}"""
        assertEquals("first", backend.prepare(item).title)
    }

    @Test
    fun downloadReportsProgressStagesAndFile() = runTest {
        val out = tmp.newFile("5.mp4")
        runner.lines = listOf(
            "[download] Destination: x",
            "GRABIT|18|50|100|NA|10|5",
            "[Merger] Merging formats",
            "GRABIT_FILE|${out.path}",
        )
        val events = mutableListOf<BackendEvent>()
        val file = backend.download(item, Prepared(streams = mapOf("18" to 100L)), tmp.root) { events += it }
        assertEquals(out, file)
        assertEquals(0.5f, (events[0] as BackendEvent.Progress).fraction, 0.001f)
        assertEquals(BackendEvent.PostProcessing, events[1])
        assertTrue("[Merger]" in logs.read(5))
        assertFalse("GRABIT" in logs.read(5))
    }

    @Test
    fun timeLeftCoversAllStreams() = runTest {
        val out = tmp.newFile("5.mp4")
        runner.lines = listOf("GRABIT|137|50|100|NA|10|5", "GRABIT_FILE|${out.path}")
        val events = mutableListOf<BackendEvent>()
        backend.download(item, Prepared(streams = mapOf("137" to 100L, "140" to 100L)), tmp.root) { events += it }
        assertEquals(15L, (events.single() as BackendEvent.Progress).etaSeconds)
    }

    @Test
    fun halfConvertedAudioIsNeverTakenForTheResult() = runTest {
        val source = tmp.newFile("5.140.m4a")
        val half = tmp.newFile("5.140.mp3")
        runner.lines = listOf("GRABIT_FILE|${half.path}")
        val result = runCatching { backend.download(item.copy(isAudioOnly = true), Prepared(), tmp.root) {} }
        assertTrue(result.exceptionOrNull() is IOException)
        assertTrue(source.exists())
    }

    @Test
    fun missingOutputFileIsAnError() = runTest {
        runner.lines = listOf("GRABIT_FILE|${File(tmp.root, "nope.mp4").path}")
        val error = runCatching { backend.download(item, Prepared(), tmp.root) {} }.exceptionOrNull()
        assertTrue(error is IOException)
    }
}
