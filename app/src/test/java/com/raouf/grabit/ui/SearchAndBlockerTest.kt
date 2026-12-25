package com.raouf.grabit.ui

import com.raouf.grabit.Words
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.junit.runner.RunWith
import android.app.Application
import com.google.gson.JsonParser
import com.raouf.grabit.data.downloader.VideoExtractor
import com.raouf.grabit.domain.model.linkIn
import com.raouf.grabit.engine.BrowserSessions
import com.raouf.grabit.engine.ErrorClassifier
import com.raouf.grabit.ui.browser.AdBlocker
import com.raouf.grabit.ui.search.clock
import com.raouf.grabit.ui.search.shortCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SearchAndBlockerTest {

    @Before
    fun language() = Words.start(ApplicationProvider.getApplicationContext())

    @Test
    fun linksAreToldFromWords() {
        assertEquals("https://e.com/v", linkIn("Look at this https://e.com/v now"))
        assertEquals("https://youtu.be/abc", linkIn(" youtu.be/abc "))
        assertEquals("https://www.ted.com", linkIn("www.ted.com"))
        listOf("lofi", "mr.robot", "AC/DC live", "what is 3.5/2 worth").forEach { assertNull(it, linkIn(it)) }
    }

    @Test
    fun soundCloudResultsKeepTheirPage() {
        val json = """{"entries":[{"url":"https://api.soundcloud.com/tracks/1","webpage_url":"https://soundcloud.com/a/b","title":"T","duration":62.8},
            {"url":"https://www.youtube.com/watch?v=1","title":"Y","channel":"C","view_count":5,"live_status":"is_live"},{"title":"no address"}]}"""
        val results = VideoExtractor.searchResults(JsonParser.parseString(json).asJsonObject)
        assertEquals(listOf("https://soundcloud.com/a/b", "https://www.youtube.com/watch?v=1"), results.map { it.url })
        assertEquals(62L, results[0].duration)
        assertTrue(results[1].live)
    }

    @Test
    fun onlyARealYouTubeAccountCounts() {
        assertFalse(BrowserSessions.isSignedInToYouTube("VISITOR_INFO1_LIVE=a; YSC=b"))
        assertTrue(BrowserSessions.isSignedInToYouTube("YSC=b; SAPISID=c"))
        assertEquals("https://www.youtube.com/", BrowserSessions.accountPage("https://youtu.be/abc"))
        assertEquals("https://e.com/a", BrowserSessions.accountPage("https://e.com/a"))
        assertTrue(ErrorClassifier.asksToSignIn(IOException("ERROR: Sign in to confirm you\u2019re not a bot")))
        assertFalse(ErrorClassifier.asksToSignIn(IOException("HTTP Error 403")))
    }

    @Test
    fun numbersAreShort() {
        assertEquals(listOf("0:05", "10:35", "1:02:03"), listOf(5L, 635L, 3723L).map(::clock))
        assertEquals(listOf("999", "23K", "1.2M", "23M", "1.5B"), listOf(999L, 23_400L, 1_250_000L, 23_717_498L, 1_540_000_000L).map(::shortCount))
    }

    @Test
    fun adsAreBlockedAndSitesAreNot() {
        assertTrue(AdBlocker.shouldBlock("https://x.y.doubleclick.net/a"))
        assertTrue(AdBlocker.isAdNetwork("https://main.exoclick.com/pop"))
        assertTrue(AdBlocker.shouldBlock("https://cdn.other.com/ads/a.js", "https://news.com/"))
        assertFalse(AdBlocker.shouldBlock("https://img.news.com/sponsors/logo.png", "https://news.com/"))
        assertFalse(AdBlocker.shouldBlock("https://connect.facebook.net/sdk.js", "https://news.com/"))
        assertFalse(AdBlocker.isAdNetwork("https://notdoubleclick.net/"))
    }
}
