package com.raouf.grabit.engine

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext

class PartialGuardTest {
    @get:Rule val tmp = TemporaryFolder()
    private var boot = "1"
    private val guard = PartialGuard({ boot }, EmptyCoroutineContext)
    private val good = ByteArray(1000) { it.toByte() }
    private fun file(name: String) = File(tmp.root, name)

    @Test
    fun bytesWrittenAfterTheCheckpointAreDroppedAfterARestart() = runTest {
        file("5.mp4.part").writeBytes(good)
        guard.checkpoint(tmp.root, live = true)
        file("5.mp4.part").appendBytes(ByteArray(500))
        boot = "2"
        guard.restore(tmp.root)
        assertArrayEquals(good, file("5.mp4.part").readBytes())
    }

    @Test
    fun nothingIsLostWithoutARestart() = runTest {
        file("5.mp4.part").writeBytes(good)
        guard.checkpoint(tmp.root, live = true)
        file("5.mp4.part").appendBytes(ByteArray(500))
        guard.restore(tmp.root)
        assertEquals(1500, file("5.mp4.part").length())
    }

    @Test
    fun unknownFilesAreDroppedAfterARestart() = runTest {
        guard.checkpoint(tmp.root, live = true)
        file("5.mp4.part").writeBytes(good)
        boot = "2"
        guard.restore(tmp.root)
        assertFalse(file("5.mp4.part").exists())
    }

    @Test
    fun partialsWithoutAnyRecordAreDropped() = runTest {
        file("5.mp4.part").writeBytes(good)
        guard.restore(tmp.root)
        assertFalse(file("5.mp4.part").exists())
    }

    @Test
    fun aStopBeforeTheFirstCheckpointLosesNothing() = runTest {
        guard.begin(tmp.root)
        file("5.mp4.part").writeBytes(good)
        guard.restore(tmp.root)
        assertArrayEquals(good, file("5.mp4.part").readBytes())
        boot = "2"
        guard.restore(tmp.root)
        assertFalse(file("5.mp4.part").exists())
    }

    @Test
    fun streamCompletedAfterTheCheckpointGoesBackToPartial() = runTest {
        file("5.f137.mp4.part").writeBytes(good)
        guard.checkpoint(tmp.root, live = true)
        file("5.f137.mp4.part").appendBytes(ByteArray(500))
        file("5.f137.mp4.part").renameTo(file("5.f137.mp4"))
        boot = "2"
        guard.restore(tmp.root)
        assertFalse(file("5.f137.mp4").exists())
        assertArrayEquals(good, file("5.f137.mp4.part").readBytes())
    }

    @Test
    fun fragmentPositionGoesBackWithItsBytes() = runTest {
        file("5.mp4.part").writeBytes(good)
        file("5.mp4.ytdl").writeText("""{"index":3}""")
        guard.checkpoint(tmp.root, live = true)
        file("5.mp4.part").appendBytes(ByteArray(500))
        file("5.mp4.ytdl").writeText("""{"index":4}""")
        file("5.mp4.part-Frag5").writeText("x")
        boot = "2"
        guard.restore(tmp.root)
        assertArrayEquals(good, file("5.mp4.part").readBytes())
        assertEquals("""{"index":3}""", file("5.mp4.ytdl").readText())
        assertFalse(file("5.mp4.part-Frag5").exists())
    }

    @Test
    fun aSecondRestartBeforeTheNextCheckpointKeepsTheGoodBytes() = runTest {
        file("5.mp4.part").writeBytes(good)
        guard.checkpoint(tmp.root, live = true)
        boot = "2"; guard.restore(tmp.root)
        boot = "3"; guard.restore(tmp.root)
        assertArrayEquals(good, file("5.mp4.part").readBytes())
    }

    @Test
    fun stoppedFragmentedStreamGoesBackToItsLastMatchingRecord() = runTest {
        file("5.mp4.part").writeBytes(good)
        file("5.mp4.ytdl").writeText("3")
        guard.track(tmp.root)
        // Killed after the fragment was added but before its position was saved.
        file("5.mp4.part").appendBytes(ByteArray(500))
        guard.checkpoint(tmp.root, live = false)
        guard.restore(tmp.root)
        assertArrayEquals(good, file("5.mp4.part").readBytes())
        assertEquals("3", file("5.mp4.ytdl").readText())
    }

    @Test
    fun fullDiskKeepsThePreviousRecord() = runTest {
        file("5.mp4.part").writeBytes(good)
        guard.checkpoint(tmp.root, live = true)
        val before = file(".synced").readText()
        file(".synced.tmp").mkdir() // makes writing fail
        file("5.mp4.part").appendBytes(ByteArray(500))
        guard.checkpoint(tmp.root, live = true)
        assertEquals(before, file(".synced").readText())
    }

    @Test
    fun notesFromBeforeTheRestartAreNotUsedAfterIt() = runTest {
        file("5.mp4.part").writeBytes(good)
        file("5.mp4.ytdl").writeText("3")
        guard.checkpoint(tmp.root, live = true)
        file("5.mp4.part").appendBytes(good)
        file("5.mp4.ytdl").writeText("4")
        guard.track(tmp.root)
        boot = "2"
        guard.restore(tmp.root)
        guard.restore(tmp.root) // the app is killed right after starting again
        assertArrayEquals(good, file("5.mp4.part").readBytes())
        assertEquals("3", file("5.mp4.ytdl").readText())
    }
}
