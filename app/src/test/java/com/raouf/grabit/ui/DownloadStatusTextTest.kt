package com.raouf.grabit.ui

import com.raouf.grabit.Words
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.junit.runner.RunWith
import android.app.Application
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.model.LiveProgress
import com.raouf.grabit.ui.components.StatusTone
import com.raouf.grabit.ui.components.UNKNOWN_FRACTION
import com.raouf.grabit.ui.components.statusLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadStatusTextTest {

    @Before
    fun language() = Words.start(ApplicationProvider.getApplicationContext())

    private val base = Download(url = "u", title = "t", thumbnail = null, source = VideoSource.OTHER, status = DownloadStatus.QUEUED)

    @Test
    fun everyStatusSaysSomething() = DownloadStatus.entries.forEach {
        assertTrue(it.name, statusLine(base.copy(status = it), null, 0).text.isNotBlank())
    }

    @Test
    fun downloadingShowsSpeedAndTimeLeft() {
        val live = LiveProgress(1, 0.42f, 42, 100, 2L shl 20, 125)
        val line = statusLine(base.copy(status = DownloadStatus.DOWNLOADING), live, 0)
        assertTrue(line.text.startsWith("42% at 2"))
        assertEquals("2 min 5 s left", line.trailing)
        assertEquals(0.42f, line.fraction!!, 0f)
    }

    @Test
    fun unknownSizeShowsBytesInsteadOfZeroPercent() {
        val live = LiveProgress(1, 0f, 5L shl 20, null, null, null)
        val line = statusLine(base.copy(status = DownloadStatus.DOWNLOADING), live, 0)
        assertTrue(line.text.endsWith("MB"))
        assertEquals(UNKNOWN_FRACTION, line.fraction)
    }

    @Test
    fun waitingSaysWhy() {
        val waiting = base.copy(status = DownloadStatus.WAITING)
        assertTrue("Wi-Fi" in statusLine(waiting.copy(waitReason = "WIFI"), null, 0).text)
        assertTrue("space" in statusLine(waiting.copy(waitReason = "STORAGE"), null, 0).text)
        assertTrue("connection" in statusLine(waiting.copy(waitReason = "NETWORK"), null, 0).text)
    }

    @Test
    fun retryDelayAndMissingFileAreVisible() {
        assertEquals(StatusTone.WARNING, statusLine(base.copy(nextRetryAt = 10), null, 5).tone)
        assertEquals("In queue", statusLine(base.copy(nextRetryAt = 10), null, 11).text)
        assertEquals(StatusTone.WARNING, statusLine(base.copy(status = DownloadStatus.COMPLETED, fileMissing = true), null, 0).tone)
        assertNull(statusLine(base.copy(status = DownloadStatus.FAILED), null, 0).fraction)
    }
}
