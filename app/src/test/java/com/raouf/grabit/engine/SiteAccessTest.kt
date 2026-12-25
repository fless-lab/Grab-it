package com.raouf.grabit.engine

import com.raouf.grabit.ui.browser.FoundMedia
import com.raouf.grabit.ui.browser.MediaFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteAccessTest {

    @Test
    fun vimeoPagesUseThePublicPlayer() {
        assertEquals("https://player.vimeo.com/video/76979871", SiteLinks.withoutAccount("https://vimeo.com/76979871?share=copy"))
        assertEquals("https://player.vimeo.com/video/7?h=ab12", SiteLinks.withoutAccount("https://vimeo.com/7/ab12"))
        assertEquals("https://vimeo.com/channels/x/7", SiteLinks.withoutAccount("https://vimeo.com/channels/x/7"))
    }

    @Test
    fun cookiesAreLimitedToTheirSite() {
        assertEquals("reddit.com", BrowserSessions.siteOf("https://www.reddit.com/r/a?x=[1]"))
        assertEquals("example.co.uk", BrowserSessions.siteOf("https://example.co.uk/a"))
        assertEquals("blog.tumblr.com", BrowserSessions.siteOf("https://blog.tumblr.com/post/1"))
        val text = BrowserSessions.cookieFile("reddit.com", "a=1; token=x=y; broken", 0)!!
        assertTrue(".reddit.com\tTRUE\t/\tTRUE\t2592000\ttoken\tx=y\n" in text)
        assertEquals(3, text.trim().lines().size)
        assertNull(BrowserSessions.cookieFile("reddit.com", null, 0))
    }

    @Test
    fun mediaOnAPageIsRecognised() {
        assertEquals("MP4", MediaFinder.fromRequest("https://va.media.tumblr.com/a_720.mp4?x=1")?.type)
        assertEquals(FoundMedia.Kind.STREAM, MediaFinder.fromRequest("https://v.redd.it/a/HLSPlaylist.m3u8?a=[b]")?.kind)
        assertNull(MediaFinder.fromRequest("https://a.com/seg-1.ts"))
        assertNull(MediaFinder.fromRequest("https://r1.googlevideo.com/x.mp4"))
        assertNull(MediaFinder.fromPlayer("blob:https://a.com/1"))
        assertEquals(FoundMedia.Kind.VIDEO, MediaFinder.fromPlayer("https://cf-st.sc-cdn.net/d/abc.1322.IRZXSOY")?.kind)
    }
}
