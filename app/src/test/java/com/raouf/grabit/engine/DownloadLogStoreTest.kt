package com.raouf.grabit.engine

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadLogStoreTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun keepsOnlyLast200Lines() = runBlocking {
        val store = DownloadLogStore(ctx)
        repeat(250) { store.append(1, "line $it") }
        store.flush(1)

        val lines = DownloadLogStore(ctx).read(1).lines()
        assertEquals(200, lines.size)
        assertEquals("line 50", lines.first())
    }

    @Test
    fun appendAfterRestartKeepsPreviousLines() = runBlocking {
        DownloadLogStore(ctx).apply { append(3, "before"); flush(3) }
        val restarted = DownloadLogStore(ctx)
        restarted.append(3, "after")
        assertEquals("before\nafter", restarted.read(3))
    }

    @Test
    fun deleteRemovesFile() = runBlocking {
        val store = DownloadLogStore(ctx)
        store.append(2, "x")
        store.flush(2)
        store.delete(2)
        assertEquals("", store.read(2))
        assertFalse(File(ctx.filesDir, "logs/2.log").exists())
    }
}
