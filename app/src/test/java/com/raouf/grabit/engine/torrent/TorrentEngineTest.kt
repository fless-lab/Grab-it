package com.raouf.grabit.engine.torrent

import com.raouf.grabit.engine.BootId
import com.raouf.grabit.engine.direct.Journal
import com.raouf.grabit.engine.direct.Span
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack.bool_types
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.random.Random

/** The real engine, against another one sharing files on this computer. */
class TorrentEngineTest {

    @get:Rule val folder = TemporaryFolder()

    private val shared by lazy { folder.newFolder("shared") }
    private val film = Random(1).nextBytes(FILM_BYTES)
    private val note = "Bonjour".toByteArray()
    private val song = Random(2).nextBytes(1_500_000)
    private lateinit var torrent: ByteArray
    private var sharing: SessionManager? = null
    private var boot = "1"
    private val root by lazy { File(folder.root, "torrents") }
    private val engine by lazy { TorrentEngine(root, BootId { boot }, tune = ::onlyHere, lingerMs = 300) }

    @Before
    fun prepare() {
        File(shared, "Serie/S1").mkdirs()
        File(shared, "Serie/S1/Episode 10.mkv").writeBytes(film)
        File(shared, "Serie/lisez moi.txt").writeBytes(note)
        File(shared, "Serie/S1/theme.mp3").writeBytes(song)
        torrent = describe("Serie", listOf("S1/Episode 10.mkv" to film, "S1/theme.mp3" to song, "lisez moi.txt" to note))
    }

    /** Written here: the library's own way of doing it takes over the signals Java needs, and crashes the tests. */
    private fun describe(name: String, files: List<Pair<String, ByteArray>>, pieceBytes: Int = 64 * 1024): ByteArray {
        val out = ByteArrayOutputStream()
        fun text(value: String) = value.toByteArray().let { out.write("${it.size}:".toByteArray()); out.write(it) }
        fun raw(value: String) = out.write(value.toByteArray())
        raw("d4:infod5:filesl")
        files.forEach { (path, content) ->
            raw("d6:lengthi${content.size}e4:pathl")
            path.split('/').forEach(::text)
            raw("ee")
        }
        raw("e4:name")
        text(name)
        raw("12:piece lengthi${pieceBytes}e6:pieces")
        val all = files.fold(ByteArray(0)) { before, (_, content) -> before + content }
        val sums = all.asList().chunked(pieceBytes) { MessageDigest.getInstance("SHA-1").digest(it.toByteArray()) }
        raw("${sums.size * 20}:")
        sums.forEach(out::write)
        raw("ee")
        return out.toByteArray()
    }

    @After
    fun stop() { sharing?.stop() }

    /** Shares the files, and lets the engine know where. */
    private fun share(): String {
        val settings = SettingsPack().apply(::onlyHere)
        val session = SessionManager(false).apply { start(SessionParams(settings).apply { setPosixDiskIO() }) }.also { sharing = it }
        session.download(TorrentInfo(torrent), shared)
        while (session.swig().listen_port() == 0) Thread.sleep(20)
        val info = TorrentInfo(torrent)
        while (session.find(info.infoHash())?.status()?.isSeeding != true) Thread.sleep(20)
        return "&x.pe=127.0.0.1%3A${session.swig().listen_port()}"
    }

    private fun onlyHere(settings: SettingsPack) {
        settings.listenInterfaces("127.0.0.1:0")
        settings.setEnableDht(false)
        settings.setEnableLsd(false)
        settings.setBoolean(bool_types.enable_upnp.swigValue(), false)
        settings.setBoolean(bool_types.enable_natpmp.swigValue(), false)
        settings.setBoolean(bool_types.allow_multiple_connections_per_ip.swigValue(), true)
    }

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(50_000) { block() } }

    private fun Torrent.file(end: String) = files.single { it.path.endsWith(end) }

    @Test
    fun aTorrentFileSaysWhatItHolds() = test {
        val about = engine.keep(torrent)
        assertEquals("Serie", about.name)
        assertEquals(setOf("S1/Episode 10.mkv", "S1/theme.mp3", "lisez moi.txt"), about.files.map { it.path }.toSet())
        val episode = about.file("mkv")
        assertEquals("Episode 10" to "mkv", episode.title to episode.extension)
        assertEquals(FILM_BYTES.toLong(), episode.bytes)
        assertEquals(about, engine.open(about.link))
    }

    @Test
    fun anythingElseIsRefused() = test {
        listOf("<html>".toByteArray(), ByteArray(0), torrent.copyOf(200)).forEach {
            try {
                engine.keep(it)
                fail()
            } catch (e: IOException) {
                assertTrue(e.message!!, "Unsupported URL" in e.message!!)
            }
        }
    }

    @Test
    fun aMagnetLinkIsEnoughToGetOneFile() = test {
        val hash = TorrentInfo(torrent).infoHash().toHex()
        val link = "magnet:?xt=urn:btih:$hash" + share()
        val about = engine.open(link)
        assertEquals("Serie", about.name)
        val seen = mutableListOf<Long>()
        // The address of who shares isn't in the kept link: it was remembered
        val file = engine.fetch(link, about.file("mkv").index, inOrder = true, speedLimit = 0) { seen += it.done }
        assertArrayEquals(film, file.readBytes())
        assertEquals(FILM_BYTES.toLong(), seen.last())
        assertFalse("Nothing else was asked for", engine.folderOf(about.key, about.file("mp3").index).walk().any { it.isFile })
    }

    @Test
    fun severalFilesAtOnceThenOneAfterwards() = thenOneMore(1_500) // Everything is closed by then

    @Test
    fun theNextFileStartsWithoutWaitingForItsSources() = thenOneMore(150)

    private fun thenOneMore(pause: Long) = test {
        val link = "magnet:?xt=urn:btih:${TorrentInfo(torrent).infoHash().toHex()}" + share()
        val about = engine.open(link)
        val jobs = listOf("mkv" to film, "mp3" to song).map { (end, content) ->
            CoroutineScope(Dispatchers.Default).launch {
                val file = engine.fetch(link, about.file(end).index, inOrder = end == "mkv", speedLimit = 0) {}
                val taken = File(folder.root, "taken.$end")
                assertTrue(file.renameTo(taken))
                assertArrayEquals(content, taken.readBytes())
            }
        }
        jobs.forEach { it.join(); assertFalse(it.isCancelled) }
        delay(pause)
        val since = System.nanoTime()
        val last = engine.fetch(link, about.file("txt").index, inOrder = false, speedLimit = 0) {}
        assertArrayEquals(note, last.readBytes())
        assertTrue((System.nanoTime() - since) / 1_000_000 < 15_000)
    }

    @Test
    fun aFileTakenAwayCanBeAskedForAgain() = test {
        val link = "magnet:?xt=urn:btih:${TorrentInfo(torrent).infoHash().toHex()}" + share()
        val about = engine.open(link)
        for ((end, content) in listOf("mkv" to film, "txt" to note, "mkv" to film, "txt" to note)) {
            val file = engine.fetch(link, about.file(end).index, inOrder = end == "mkv", speedLimit = 0) {}
            assertArrayEquals(content, file.readBytes())
            assertTrue(file.delete())
        }
        delay(1_500)
        val again = engine.fetch(link, about.file("mkv").index, inOrder = true, speedLimit = 0) {}
        assertArrayEquals(film, again.readBytes())
        delay(1_500)
        engine.tidy(emptySet())
        assertFalse(again.exists())
        assertArrayEquals(film, engine.fetch(link, about.file("mkv").index, inOrder = true, speedLimit = 0) {}.readBytes())
    }

    @Test
    fun aFileAskedForAgainLeavesTheOthersGoing() = test {
        val link = "magnet:?xt=urn:btih:${TorrentInfo(torrent).infoHash().toHex()}" + share()
        val about = engine.open(link)
        val small = about.file("txt").index
        assertTrue(engine.fetch(link, small, inOrder = false, speedLimit = 0) {}.delete())
        var done = 0L
        val job = CoroutineScope(Dispatchers.Default).async { engine.fetch(link, about.file("mkv").index, inOrder = true, speedLimit = 3_000_000) { done = it.done } }
        while (done < 2_000_000) delay(50)
        assertArrayEquals(note, engine.fetch(link, small, inOrder = false, speedLimit = 3_000_000) {}.readBytes())
        assertArrayEquals(film, job.await().readBytes())
    }

    @Test
    fun killedWhileFetchingAgain() = killed(before = true)

    @Test
    fun killedTheFirstTime() = killed(before = false)

    /** The folder as it is at some moment is all that a killed app leaves. */
    private fun killed(before: Boolean) = test {
        val link = "magnet:?xt=urn:btih:${TorrentInfo(torrent).infoHash().toHex()}" + share()
        val about = engine.open(link)
        val index = about.file("mkv").index
        if (before) {
            assertTrue(engine.fetch(link, index, inOrder = true, speedLimit = 0) {}.delete())
            delay(1_500)
        }
        var done = 0L
        val job = CoroutineScope(Dispatchers.Default).launch { engine.fetch(link, index, inOrder = true, speedLimit = 3_000_000) { done = it.done } }
        while (done < 5_000_000) delay(20)
        val left = File(folder.root, "left").also { root.copyRecursively(it) }
        job.cancelAndJoin()
        val next = TorrentEngine(left, BootId { boot }, tune = ::onlyHere, lingerMs = 300)
        assertArrayEquals(film, next.fetch(link, index, inOrder = true, speedLimit = 0) {}.readBytes())
    }

    @Test
    fun aStoppedFileGoesOnAndCanBeReadMeanwhile() = test {
        val link = "magnet:?xt=urn:btih:${TorrentInfo(torrent).infoHash().toHex()}" + share()
        val about = engine.open(link)
        val index = about.file("mkv").index
        var done = 0L
        val job = CoroutineScope(Dispatchers.Default).launch { engine.fetch(link, index, inOrder = true, speedLimit = 3_000_000) { done = it.done } }
        while (done < 5_000_000) delay(50)
        job.cancelAndJoin()
        assertTrue("The speed limit isn't followed", done < 9_000_000)
        val part = engine.folderOf(about.key, index).listFiles()!!.single { it.name.endsWith(".part") }
        val spans = Journal.doneOf(part)!!
        assertEquals(0L, spans.first().start)
        // Only what is just arriving may be missing from the first half
        val half = done / 2
        val there = spans.sumOf { (minOf(it.end, half) - it.start).coerceAtLeast(0) }
        assertTrue("Not from the start on: $spans", there > half * 7 / 10)
        spans.forEach { span ->
            assertArrayEquals(film.copyOfRange(span.start.toInt(), span.end.toInt()), part.readBytes().copyOfRange(span.start.toInt(), span.end.toInt()))
        }
        var first = -1L
        val file = engine.fetch(link, index, inOrder = true, speedLimit = 0) { if (first < 0 && it.done > 0) first = it.done }
        assertTrue("Only $first bytes left of $done", first >= done - 1_000_000)
        assertArrayEquals(film, file.readBytes())
    }

    @Test
    fun afterAPowerCutEverythingIsCheckedAgain() = test {
        val link = "magnet:?xt=urn:btih:${TorrentInfo(torrent).infoHash().toHex()}" + share()
        val about = engine.open(link)
        val index = about.file("mkv").index
        var done = 0L
        val job = CoroutineScope(Dispatchers.Default).launch { engine.fetch(link, index, inOrder = true, speedLimit = 3_000_000) { done = it.done } }
        while (done < 5_000_000) delay(50)
        job.cancelAndJoin()
        assertTrue("The speed limit isn't followed", done < 9_000_000)
        val part = engine.folderOf(about.key, index).listFiles()!!.single { it.name.endsWith(".part") }
        part.writeBytes(ByteArray(part.length().toInt()))
        boot = "2"
        assertArrayEquals(film, engine.fetch(link, index, inOrder = true, speedLimit = 0) {}.readBytes())
    }

    @Test
    fun nobodyToAskIsSaid() = test {
        try {
            engine.open("magnet:?xt=urn:btih:0123456789012345678901234567890123456789", timeoutMs = 1_500)
            fail()
        } catch (_: NoSourcesException) {
        }
    }

    @Test
    fun whatNoDownloadNeedsIsRemoved() = test {
        val about = engine.keep(torrent)
        val data = engine.folderOf(about.key, 0).apply { mkdirs() }
        engine.tidy(setOf(about.key))
        assertTrue(data.isDirectory)
        engine.tidy(emptySet())
        assertFalse(data.exists())
        assertEquals(about, engine.open(about.link)) // Just read: maybe about to be used
    }

    @Test
    fun readablePartsOfAFile() {
        assertEquals(listOf(Span(0, 150), Span(250, 300)), TorrentEngine.spansOf(2..5, 100, 250, 300) { it == 2 || it == 3 || it == 5 }.let { listOf(Span(it[0].start, it[0].end), Span(it[1].start, it[1].end)) })
    }

    @Test
    fun links() {
        val hash = "ABCDEF0123456789ABCDEF0123456789ABCDEF01"
        assertTrue(isTorrentLink("magnet:?xt=urn:btih:$hash&dn=x"))
        assertTrue(isTorrentLink("https://a.b/x.torrent?k=1"))
        assertFalse(isTorrentLink("https://a.b/x.zip"))
        assertEquals(hash.lowercase(), torrentKey("magnet:?dn=a&xt=urn:btih:$hash"))
    }

    companion object {
        private const val FILM_BYTES = 14_000_000

        @BeforeClass
        @JvmStatic
        fun useTheEngineOfThisComputer() {
            val library = Files.createTempFile("libtorrent4j", ".so").toFile().apply { deleteOnExit() }
            val name = if (System.getProperty("os.arch") == "aarch64") "arm64" else "x86_64"
            TorrentEngineTest::class.java.getResourceAsStream("/lib/$name/libtorrent4j.so")!!.use { input -> library.outputStream().use(input::copyTo) }
            System.setProperty("libtorrent4j.jni.path", library.path)
        }
    }
}
