package com.raouf.grabit.engine.direct

import com.raouf.grabit.engine.BootId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

class DirectDownloadTest {

    @get:Rule val folder = TemporaryFolder()

    /** A real server on this computer, with the bad habits asked for. */
    private inner class Server(@Volatile var content: ByteArray) {
        @Volatile var parts = true
        @Volatile var version = "\"v1\""
        @Volatile var mostAtOnce = 100
        @Volatile var cutEvery = Int.MAX_VALUE
        @Volatile var pauseMs = 0L
        /** Announces parts, then sends the whole file. */
        @Volatile var liesAboutParts = false
        val ranges = CopyOnWriteArrayList<String>()
        val busy = AtomicInteger()
        val most = AtomicInteger()
        private val socket = ServerSocket(0)
        val url get() = "http://127.0.0.1:${socket.localPort}/film.mkv"

        init {
            thread(isDaemon = true) {
                try {
                    while (true) socket.accept().let { thread(isDaemon = true) { serve(it) } }
                } catch (_: SocketException) {
                }
            }
        }

        private fun serve(client: Socket) = client.use {
            try {
                val input = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                while (true) {
                    if (input.readLine() == null) return@use
                    val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    answer(client, headers["range"], headers["if-range"]) || return@use
                }
            } catch (_: IOException) {
            }
        }

        /** False once the connection is closed. */
        private fun answer(client: Socket, range: String?, ifRange: String?): Boolean {
            val out = client.getOutputStream()
            val body = content
            range?.let { ranges += it }
            val probe = range == "bytes=0-0"
            val now = busy.incrementAndGet()
            try {
                if (now > mostAtOnce && !probe) {
                    out.write("HTTP/1.1 503 Busy\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    return true
                }
                most.accumulateAndGet(now, ::maxOf)
                val asked = range?.removePrefix("bytes=")?.split('-')?.takeIf { parts && (ifRange == null || ifRange == version) && !(liesAboutParts && !probe) }
                val from = asked?.get(0)?.toInt() ?: 0
                val to = asked?.get(1)?.toIntOrNull() ?: (body.size - 1)
                val status = if (asked != null) "206 Partial\r\nContent-Range: bytes $from-$to/${body.size}" else "200 OK"
                out.write("HTTP/1.1 $status\r\nETag: $version\r\nContent-Type: video/x-matroska\r\nContent-Length: ${to - from + 1}\r\n\r\n".toByteArray())
                var at = from
                while (at <= to) {
                    if (at - from >= cutEvery) { client.close(); return false }
                    val count = minOf(16 * 1024, to - at + 1)
                    out.write(body, at, count)
                    at += count
                    if (pauseMs > 0) Thread.sleep(pauseMs)
                }
                return true
            } finally {
                busy.decrementAndGet()
            }
        }

        fun close() = socket.close()
    }

    private val servers = mutableListOf<Server>()
    private fun serve(size: Int, seed: Int = 1) = Server(Random(seed).nextBytes(size)).also { servers += it }

    @After
    fun stop() = servers.forEach { it.close() }

    private var boot = "1"
    private val nobody = Caller(null, null) { null }
    private val client = OkHttpClient.Builder().protocols(listOf(Protocol.HTTP_1_1)).readTimeout(5, TimeUnit.SECONDS).build()
    private val download = DirectDownload(client, BootId { boot })
    private val target by lazy { File(folder.root, "file.mkv.part") }

    private suspend fun fetch(server: Server, limit: Long = 0, remote: RemoteFile? = null, onProgress: (DirectDownload.Progress) -> Unit = {}) =
        download.fetch(remote ?: download.look(server.url, nobody)!!, nobody, target, limit, onProgress)

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(40_000) { block() } }

    @Test
    fun severalConnectionsRebuildTheFile() = test {
        val server = serve(12_345_678).apply { pauseMs = 1 }
        val seen = CopyOnWriteArrayList<Long>()
        fetch(server) { seen += it.done }
        assertArrayEquals(server.content, target.readBytes())
        assertTrue("only ${server.most.get()} at once", server.most.get() in 4..DirectDownload.CONNECTIONS)
        assertEquals(seen.sorted(), seen)
        assertEquals(12_345_678L, seen.last())
    }

    @Test
    fun aSmallFileNeedsOneConnection() = test {
        val server = serve(1000)
        fetch(server)
        assertArrayEquals(server.content, target.readBytes())
        assertEquals(1, server.most.get())
    }

    @Test
    fun aServerThatOnlyAllowsTwoConnectionsStillGivesTheFile() = test {
        val server = serve(6_000_000).apply { mostAtOnce = 2; pauseMs = 1 }
        fetch(server)
        assertArrayEquals(server.content, target.readBytes())
    }

    @Test
    fun cutConnectionsGoOnWhereTheyStopped() = test {
        val server = serve(5_000_000).apply { cutEvery = 700_000 }
        fetch(server)
        assertArrayEquals(server.content, target.readBytes())
    }

    @Test
    fun withoutPartsTheFileComesInOneGo() = test {
        val server = serve(3_000_000).apply { parts = false }
        assertFalse(download.look(server.url, nobody)!!.inParts)
        fetch(server)
        assertArrayEquals(server.content, target.readBytes())
        assertNull(Journal.doneOf(target))
    }

    /** Stops [server]'s download half way, then says how much was there. */
    private suspend fun stopHalfWay(server: Server): Long {
        server.pauseMs = 8
        var done = 0L
        val job = kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch { fetch(server) { done = it.done } }
        while (done < server.content.size / 4) kotlinx.coroutines.delay(20)
        val asked = System.nanoTime()
        job.cancelAndJoin()
        assertTrue("stopping must be immediate", System.nanoTime() - asked < 1_000_000_000)
        server.pauseMs = 0
        server.ranges.clear()
        return done
    }

    @Test
    fun aStoppedDownloadGoesOnFromWhatIsThere() = test {
        val server = serve(8_000_000)
        val done = stopHalfWay(server)
        val front = Journal.doneOf(target)!!.first().also { assertEquals(0L, it.start) }.end
        assertTrue(front in 1..target.length())
        assertArrayEquals(server.content.copyOf(front.toInt()), target.readBytes().copyOf(front.toInt()))
        var first: Long? = null
        fetch(server) { if (first == null) first = it.done }
        assertTrue(first!! >= done)
        assertFalse(server.ranges.drop(1).any { it.startsWith("bytes=0-") })
        assertArrayEquals(server.content, target.readBytes())
    }

    @Test
    fun afterAPowerCutOnlyWhatWasForcedToDiskCounts() = test {
        val server = serve(8_000_000)
        stopHalfWay(server)
        boot = "2"
        // Nothing had been forced to disk yet: the bytes may be wrong
        target.writeBytes(ByteArray(target.length().toInt()))
        fetch(server)
        assertArrayEquals(server.content, target.readBytes())
    }

    @Test
    fun anotherFileAtTheSameAddressStartsOver() = test {
        val server = serve(8_000_000)
        stopHalfWay(server)
        server.content = Random(9).nextBytes(8_000_000)
        server.version = "\"v2\""
        fetch(server)
        assertArrayEquals(server.content, target.readBytes())
    }

    @Test
    fun aFileThatChangesMeanwhileIsNoticed() = test {
        val server = serve(4_000_000)
        val before = download.look(server.url, nobody)!!
        server.version = "\"v2\""
        try {
            fetch(server, remote = before)
            fail("Two versions would be mixed")
        } catch (_: FileChangedException) {
        }
        server.version = "\"v1\""
        server.liesAboutParts = true
        try {
            fetch(server, remote = before)
            fail("The whole file is not the part that was asked for")
        } catch (_: FileChangedException) {
        }
    }

    @Test
    fun theLimitCoversAllConnectionsTogether() = test {
        val server = serve(3_000_000)
        val start = System.nanoTime()
        fetch(server, limit = 1_500_000)
        val seconds = (System.nanoTime() - start) / 1e9
        assertTrue("$seconds s", seconds in 1.6..4.0)
        assertArrayEquals(server.content, target.readBytes())
    }

    @Test
    fun aMissingFileIsAnErrorAtOnce() = test {
        val server = serve(10).apply { close() }
        try {
            download.look(server.url, nobody)
            fail()
        } catch (e: IOException) {
            assertFalse(e is DirectDownload.HttpException)
        } catch (e: CancellationException) {
            fail("A lost connection is not a stop")
        }
    }
}
