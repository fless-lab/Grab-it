package com.raouf.grabit.watch

import com.google.gson.JsonParser
import com.raouf.grabit.data.downloader.VideoExtractor
import com.raouf.grabit.watch.PlayingFrom.FILE
import com.raouf.grabit.watch.PlayingFrom.NOTHING
import com.raouf.grabit.watch.PlayingFrom.PARTS
import com.raouf.grabit.watch.PlayingFrom.SITE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextSourceTest {

    private fun next(
        now: PlayingFrom, available: Long? = null, position: Long = 0, finished: Boolean = false, site: Boolean = false, failed: Boolean = false,
        slow: Boolean = false,
    ) = nextSource(now, finished, available, position, site, failed, slow)

    @Test
    fun whatHasArrivedComesFirst() {
        assertEquals(PARTS, next(NOTHING, available = 10_000, site = true))
        assertNull(next(NOTHING, available = 1_000))
        assertNull(next(NOTHING))
        assertNull(next(PARTS, available = 10_000, site = true))
    }

    @Test
    fun theSiteFillsInWhenTooLittleIsThere() {
        assertEquals(SITE, next(NOTHING, site = true))
        assertEquals(SITE, next(NOTHING, available = 20_000, position = 60_000, site = true))
        assertNull(next(SITE, available = 80_000, position = 60_000))
        assertEquals(PARTS, next(SITE, available = 110_000, position = 60_000))
        assertEquals(PARTS, next(SITE, available = Long.MAX_VALUE, position = 60_000))
        assertEquals(PARTS, next(SITE, available = 80_000, position = 60_000, slow = true))
        assertNull(next(SITE, available = 65_000, position = 60_000, slow = true))
    }

    @Test
    fun withoutTheSiteItStartsWhereItCan() {
        assertNull(next(NOTHING, failed = true))
        assertEquals(PARTS, next(NOTHING, available = 20_000, position = 60_000, failed = true))
    }

    @Test
    fun theFinishedFileAlwaysTakesOver() {
        listOf(NOTHING, PARTS, SITE).forEach { assertEquals(FILE, next(it, finished = true, available = Long.MAX_VALUE, site = true)) }
        assertNull(next(FILE, finished = true))
    }

    private fun stream(json: String) = VideoExtractor.onlineStream(JsonParser.parseString(json).asJsonObject)

    @Test
    fun theSitesAnswerBecomesAddresses() {
        val two = stream(
            """{"requested_formats":[{"url":"a","vcodec":"none","protocol":"https","http_headers":{"Referer":"r"}},
            {"url":"v","vcodec":"avc1","protocol":"m3u8_native","cookies":"id=5; Domain=.e.com; Path=/; Secure; k=v; Expires=9"}]}""",
        )!!
        assertEquals(listOf("v", "a"), two.tracks.map { it.url })
        assertEquals(listOf(true, false), two.tracks.map { it.playlist })
        assertEquals(mapOf("Cookie" to "id=5; k=v"), two.tracks[0].headers)
        assertEquals(mapOf("Referer" to "r"), two.tracks[1].headers)
        assertEquals("first", stream("""{"entries":[{"url":"first"},{"url":"second"}]}""")!!.tracks.single().url)
        assertNull(stream("""{"title":"nothing"}"""))
    }
}
