package com.raouf.grabit.ui

import com.raouf.grabit.Words
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.junit.runner.RunWith
import android.app.Application
import com.raouf.grabit.domain.model.siteNameOf
import com.raouf.grabit.ui.player.decodeSubtitles
import com.raouf.grabit.ui.player.shiftSubtitles
import org.junit.Assert.assertEquals
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerToolsTest {

    @Before
    fun language() = Words.start(ApplicationProvider.getApplicationContext())

    @Test
    fun movingSubtitlesOnlyTouchesTheirTimes() {
        val srt = "1\n00:00:01,500 --> 00:00:03,000\nMeet me at 10:30:00,000\n"
        assertEquals("1\n00:00:03,000 --> 00:00:04,500\nMeet me at 10:30:00,000\n", shiftSubtitles(srt, 1500))
        assertEquals("1\n00:00:00,000 --> 00:00:01,000\nMeet me at 10:30:00,000\n", shiftSubtitles(srt, -2000))
        assertEquals("00:59.900 --> 01:00.400 line:0", shiftSubtitles("00:59.400 --> 00:59.900 line:0", 500))
        assertEquals("01:00:00.100 --> 01:00:01.000", shiftSubtitles("59:59.600 --> 01:00:00.500", 500))
        assertEquals(
            "Dialogue: 0,0:00:02.25,0:00:03.00,Default,,0,0,0,,At 0:00:09.00",
            shiftSubtitles("Dialogue: 0,0:00:01.75,0:00:02.50,Default,,0,0,0,,At 0:00:09.00", 500),
        )
    }

    @Test
    fun oldSubtitleFilesKeepTheirAccents() {
        assertEquals("d\u00E9j\u00E0 vu", decodeSubtitles("d\u00E9j\u00E0 vu".toByteArray(charset("windows-1252"))))
        assertEquals("d\u00E9j\u00E0 vu", decodeSubtitles("\uFEFFd\u00E9j\u00E0 vu".toByteArray()))
        assertEquals("d\u00E9j\u00E0 vu", decodeSubtitles("d\u00E9j\u00E0 vu".toByteArray(Charsets.UTF_16)))
    }

    @Test
    fun aSiteWithoutItsOwnNameShowsItsAddress() {
        assertEquals("arte.tv", siteNameOf("https://www.arte.tv/fr/x?a=1"))
        assertEquals("10.0.2.2", siteNameOf("http://10.0.2.2:8099/slow/a.mp4"))
        assertEquals("Other site", siteNameOf("nothing"))
    }
}
