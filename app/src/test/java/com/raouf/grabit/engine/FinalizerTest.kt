package com.raouf.grabit.engine

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.model.ErrorKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import org.robolectric.util.ReflectionHelpers
import java.io.File

/** Exercises the pre-Android 10 plain-file path by faking SDK_INT; the SAF and MediaStore paths need a real device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FinalizerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val real = AndroidFileAccess(ctx)
    private lateinit var work: File

    @Before
    fun setUp() {
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 28)
        work = tmp.newFile("7.mp4").apply { writeBytes(ByteArray(3_000_000) { it.toByte() }) }
    }

    @After
    fun restoreSdk() = ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 34)

    private fun finalizer(access: FileAccess = real, treeUri: String? = null) =
        Finalizer(ctx, { SaveOptions(treeUri, autoSubfolder = true, hideFromGallery = true) }, access)

    private suspend fun Finalizer.run(onProgress: (Float) -> Unit = {}) =
        finalize(7, work, "T", VideoSource.YOUTUBE, false, onProgress)

    @Test
    fun copiesAndVerifies() = runBlocking {
        val seen = mutableListOf<Float>()
        val ok = finalizer().run { seen += it } as FinalizeResult.Ok
        val out = File(ok.location)
        assertArrayEquals(work.readBytes(), out.readBytes())
        assertEquals(work.length(), ok.size)
        assertTrue(ok.location.endsWith("Grabit/YouTube/T.mp4"))
        assertTrue(File(out.parentFile, ".nomedia").exists())
        assertEquals(seen.sorted(), seen)
        assertEquals(1f, seen.last(), 0f)
    }

    @Test
    fun uniqueNameOnCollision() = runBlocking {
        val first = finalizer().run() as FinalizeResult.Ok
        File(work.parentFile, ".dest").delete()
        val second = finalizer().run() as FinalizeResult.Ok
        assertTrue(second.location.endsWith("T (2).mp4"))
        assertTrue(File(first.location).exists())
    }

    @Test
    fun sizeMismatchFailsAndKeepsWork() = runBlocking {
        var written: String? = null
        val lying = object : FileAccess by real {
            override fun size(location: String): Long? { written = location; return 1L }
        }
        val failed = finalizer(lying).run() as FinalizeResult.Failed
        assertEquals(ErrorKind.STORAGE, failed.kind)
        assertTrue(work.exists())
        assertFalse(File(written!!).exists())
    }

    @Test
    fun copyInterruptedByProcessDeathIsRedone() = runBlocking {
        val partial = tmp.newFile("partial.mp4").apply { writeText("half") }
        File(work.parentFile, ".dest").writeText(partial.path)
        val ok = finalizer().run() as FinalizeResult.Ok
        assertFalse(partial.exists())
        assertEquals(work.length(), File(ok.location).length())
        assertTrue(ok.location.endsWith("T.mp4"))
    }

    @Test
    fun cancellationLeavesNoPartialFile() = runBlocking {
        var job: Job? = null
        job = launch { finalizer().run { job!!.cancel("stop") } }
        job.join()
        val location = File(work.parentFile, ".dest").readText()
        assertFalse(File(location).exists())
        assertTrue(work.exists())
    }

    @Test
    fun unavailablePickedFolderFailsInsteadOfSavingElsewhere() = runBlocking {
        val gone = "content://com.android.externalstorage.documents/tree/primary%3AGone"
        val result = finalizer(treeUri = gone).run()
        assertTrue(result is FinalizeResult.Failed)
        assertTrue(work.exists())
    }
}
