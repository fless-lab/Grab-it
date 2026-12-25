package com.raouf.grabit.ui

import com.raouf.grabit.ui.browser.AdBlocker
import com.raouf.grabit.ui.browser.desktopAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DesktopSiteTest {
    @Test
    fun aPhoneAddressBecomesTheOneForComputers() {
        assertEquals("https://www.facebook.com/watch", desktopAddress("https://m.facebook.com/watch"))
        assertEquals("https://www.youtube.com/watch?v=1&app=desktop#t", desktopAddress("https://m.youtube.com/watch?v=1#t"))
        assertEquals("https://www.youtube.com/?app=desktop", desktopAddress("https://www.youtube.com/?app=desktop"))
        assertEquals("https://example.com/m.page", desktopAddress("https://example.com/m.page"))
    }

    @Test
    fun linksSharedOnXAreNotAds() {
        assertFalse(AdBlocker.shouldBlock("https://t.co/abc123"))
        assertFalse(AdBlocker.isAdNetwork("https://t.co/abc123"))
    }
}
