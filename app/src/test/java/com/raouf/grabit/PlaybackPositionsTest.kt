package com.raouf.grabit

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.raouf.grabit.ui.player.PlaybackPositions
import com.raouf.grabit.ui.player.formatClock
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaybackPositionsTest {

    private val positions = PlaybackPositions(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun remembersTheMiddleOnly() {
        positions.save("a", 60_000, 600_000)
        assertEquals(60_000, positions.get("a"))
        positions.save("a", 598_000, 600_000)
        assertEquals(0, positions.get("a"))
        positions.save("a", 3_000, 600_000)
        assertEquals(0, positions.get("a"))
        positions.save("a", 60_000, -1)
        assertEquals(0, positions.get("a"))
    }

    @Test
    fun oldestVideosAreForgotten() {
        repeat(310) { positions.save("v$it", 60_000, 600_000, now = it.toLong()) }
        assertEquals(0, positions.get("v0"))
        assertEquals(60_000, positions.get("v309"))
    }

    @Test
    fun clock() {
        assertEquals("4:05", formatClock(245_000))
        assertEquals("1:02:09", formatClock(3_729_000))
    }
}
