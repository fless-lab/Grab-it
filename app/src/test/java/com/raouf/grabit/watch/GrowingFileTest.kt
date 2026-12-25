package com.raouf.grabit.watch

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.raouf.grabit.engine.PartNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GrowingFileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun part(text: String = "abc") = File(tmp.root, "5.f1.mp4.part").apply { writeText(text) }

    private fun source(file: GrowingFile, at: Long = 0) = GrowingDataSource(file).apply { open(DataSpec(Uri.parse("grabit://parts"), at, C.LENGTH_UNSET.toLong())) }

    private fun GrowingDataSource.next(): String? = ByteArray(10).let { bytes ->
        read(bytes, 0, 10).let { if (it == C.RESULT_END_OF_INPUT) null else String(bytes, 0, it) }
    }

    @Test
    fun readingWaitsForMoreAndStopsAtTheEnd() {
        val part = part()
        val source = source(GrowingFile(part))
        assertEquals("abc", source.next())
        thread { Thread.sleep(250); part.appendText("def"); Thread.sleep(250); part.renameTo(File(tmp.root, "5.f1.mp4")) }
        assertEquals("def", source.next())
        assertNull(source.next())
    }

    @Test
    fun whatWasMergedAndRemovedCanStillBeReadToTheEnd() {
        val part = part("abcdef")
        val file = GrowingFile(part)
        part.renameTo(File(tmp.root, "5.f1.mp4"))
        assertTrue(file.complete)
        File(tmp.root, "5.f1.mp4").delete()
        file.arrived = true
        val source = source(file, 2)
        assertEquals("cdef", source.next())
        assertNull(source.next())
    }

    @Test
    fun aDownloadThatStartedOverIsAnError() {
        val part = part()
        val file = GrowingFile(part)
        part.delete()
        assertTrue(file.lost)
        val error = runCatching { source(file, 3).next() }.exceptionOrNull()
        assertTrue("$error", error is IOException)
    }

    @Test
    fun waitingCanBeInterrupted() {
        var error: Throwable? = null
        val reader = thread { error = runCatching { source(GrowingFile(part()), 3).next() }.exceptionOrNull() }
        Thread.sleep(200)
        reader.interrupt()
        reader.join(2_000)
        assertTrue("$error", error is InterruptedIOException)
    }

    @Test
    fun aNoteFindsTheFilesOfEachPart() {
        val note = PartNote(10_000, listOf(PartNote.Part("140", "m4a", 5), PartNote.Part("137", "mp4", null)))
        note.write(tmp.root)
        assertEquals(note, PartNote.read(tmp.root))
        val sound = tmp.newFile("5.140+137.f140.m4a")
        assertNull(note.files(tmp.root))
        val picture = tmp.newFile("5.140+137.f137.mp4.part")
        tmp.newFile("5.140+137.f137.mp4.part-Frag3")
        tmp.newFile("5.140+137.f137.mp4.ytdl")
        assertEquals(listOf(sound, picture), note.files(tmp.root))
    }

    @Test
    fun aSingleFileIsFoundWhateverItsName() {
        val note = PartNote(null, listOf(PartNote.Part("snap", "IRZXSOY", null)))
        tmp.newFile("5.snap.en.vtt")
        tmp.newFile("5.snap.mp3")
        val video = tmp.newFile("5.snap.mp4.part")
        assertEquals(listOf(video), note.files(tmp.root))
        assertNull(PartNote.read(tmp.root))
        File(tmp.root, ".parts").writeText("{broken")
        assertNull(PartNote.read(tmp.root))
    }

    @Test
    fun aDownloadOpensOnceItsBeginningIsThere() {
        val note = PartNote(10_000, listOf(PartNote.Part("1", "mp4", 104_370)))
        assertEquals(Opening.TooEarly, WatchParts.open(tmp.root))
        note.write(tmp.root)
        val all = javaClass.getResourceAsStream("/watch/front.mp4")!!.readBytes()
        val part = File(tmp.root, "5.1.mp4.part").apply { writeBytes(all.copyOf(500)) }
        assertEquals(Opening.TooEarly, WatchParts.open(tmp.root))
        part.writeBytes(all.copyOf(all.size / 2))
        val parts = (WatchParts.open(tmp.root) as Opening.Ready).parts
        assertEquals(5_000.0, parts.availableMs()!!.toDouble(), 50.0)
        assertFalse(parts.all.single().file.complete)
        parts.arrived()
        assertNull(parts.availableMs())
        parts.close()
        part.writeBytes(javaClass.getResourceAsStream("/watch/late.mp4")!!.readBytes().copyOf(50_000))
        assertEquals(Opening.Impossible, WatchParts.open(tmp.root))
    }
}
