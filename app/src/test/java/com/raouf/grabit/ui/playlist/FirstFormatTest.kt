package com.raouf.grabit.ui.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

class FirstFormatTest {
    @Test
    fun aListSharedForItsSoundStartsOnSound() {
        val list = "https://www.youtube.com/playlist?list=PL1"
        assertEquals(ListFormat.SOUND, firstFormat(list, soundAsked = true))
        assertEquals(ListFormat.BEST, firstFormat(list, soundAsked = false))
        assertEquals(ListFormat.SOUND, firstFormat("https://soundcloud.com/a/sets/b", soundAsked = false))
    }
}
