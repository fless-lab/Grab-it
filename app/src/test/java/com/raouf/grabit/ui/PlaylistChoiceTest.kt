package com.raouf.grabit.ui

import com.raouf.grabit.Words
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.junit.runner.RunWith
import android.app.Application
import com.raouf.grabit.domain.model.PlaylistEntry
import com.raouf.grabit.domain.model.PlaylistInfo
import com.raouf.grabit.domain.model.isPlaylistUrl
import com.raouf.grabit.domain.model.listAround
import com.raouf.grabit.domain.model.videosOf
import com.raouf.grabit.ui.playlist.ListFormat
import com.raouf.grabit.ui.playlist.PlaylistState
import com.raouf.grabit.ui.playlist.isMusicSite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaylistChoiceTest {

    @Before
    fun language() = Words.start(ApplicationProvider.getApplicationContext())

    private val list = PlaylistInfo("L", null, List(4) { PlaylistEntry("https://e.com/$it", "$it", null, null) })
    private val state = PlaylistState(false, list, selected = setOf(1, 2, 3), videosHere = setOf(0), soundsHere = setOf(1, 2))

    @Test fun whatIsAlreadyHereIsLeftOut() {
        val sound = state.withFormat(ListFormat.SOUND)
        assertEquals(setOf(0, 3), sound.selected)
        assertEquals(setOf(1, 2, 3), sound.withFormat(ListFormat.HD).selected)
    }

    @Test fun aChoiceMadeByHandStays() {
        assertEquals(setOf(2), state.copy(selected = setOf(2)).withFormat(ListFormat.SOUND).selected)
    }

    @Test fun eachChoiceHasItsFormat() {
        assertEquals("res:720", ListFormat.HD.formatId)
        assertEquals("bv*+ba/b", ListFormat.BEST.formatId)
        assertEquals("ba/b", ListFormat.SOUND.formatId)
    }

    @Test fun listsAreToldFromVideos() {
        listOf(
            "https://www.youtube.com/playlist?list=PL1", "https://m.youtube.com/@BlenderOfficial", "https://www.youtube.com/@BlenderOfficial/shorts",
            "https://soundcloud.com/a/sets/b?si=1", "https://a.bandcamp.com/album/b", "https://www.dailymotion.com/playlist/x5v3u0",
        ).forEach { assertTrue(it, isPlaylistUrl(it)) }
        listOf(
            "https://www.youtube.com/watch?v=a&list=PL1", "https://youtu.be/a?list=PL1", "https://www.youtube.com/@BlenderOfficial/playlists",
            "https://soundcloud.com/a/b?in=a/sets/c", "https://a.bandcamp.com/track/b", "https://e.com/sets/1", "nothing",
        ).forEach { assertFalse(it, isPlaylistUrl(it)) }
    }

    @Test fun aVideoRemembersItsList() {
        assertEquals("https://www.youtube.com/playlist?list=PL-1_a", listAround("https://www.youtube.com/watch?v=a&list=PL-1_a&index=3"))
        assertEquals("https://www.youtube.com/playlist?list=PL1", listAround("https://youtu.be/a?list=PL1"))
        assertEquals("https://www.youtube.com/watch?v=a-b&list=RDa-b", listAround("https://m.youtube.com/watch?v=a-b&list=RDa-b&start_radio=1"))
        assertEquals("https://soundcloud.com/a/sets/c", listAround("https://soundcloud.com/a/b?in=a/sets/c&si=1"))
        listOf("https://www.youtube.com/watch?v=a", "https://www.youtube.com/watch?v=a&list=WL", "https://e.com/?list=1").forEach { assertEquals(it, null, listAround(it)) }
    }

    @Test fun aChannelOpensOnItsVideos() {
        assertEquals("https://www.youtube.com/@a/videos", videosOf("https://m.youtube.com/@a?si=1"))
        assertEquals("https://www.youtube.com/channel/UC1/videos", videosOf("https://www.youtube.com/channel/UC1/featured"))
        listOf("https://www.youtube.com/@a/shorts", "https://www.youtube.com/playlist?list=PL1", "https://e.com/@a").forEach { assertEquals(it, videosOf(it)) }
    }

    @Test fun musicSitesStartWithTheSound() {
        assertTrue(isMusicSite("https://music.youtube.com/playlist?list=1"))
        assertTrue(isMusicSite("https://artist.bandcamp.com/album/x"))
        assertFalse(isMusicSite("https://www.youtube.com/playlist?list=1"))
        assertFalse(isMusicSite("not a link"))
    }
}
