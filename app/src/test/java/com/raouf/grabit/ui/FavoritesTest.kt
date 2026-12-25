package com.raouf.grabit.ui

import com.google.gson.Gson
import com.raouf.grabit.ui.browser.Favorite
import com.raouf.grabit.ui.browser.favoritesOf
import com.raouf.grabit.ui.browser.toggled
import org.junit.Assert.assertEquals
import org.junit.Test

class FavoritesTest {
    @Test
    fun aPageIsKeptThenTakenAway() {
        val kept = toggled(emptyList(), "https://m.example.com/series?id=1", "  Series  ")
        assertEquals(listOf(Favorite("Series", "https://m.example.com/series?id=1")), kept)
        assertEquals("https://m.example.com/favicon.ico", kept.single().iconUrl)
        assertEquals(emptyList<Favorite>(), toggled(kept, "https://m.example.com/series?id=1", "Another title"))
    }

    @Test
    fun aPageWithoutTitleTakesTheNameOfItsSite() {
        assertEquals("example.com", toggled(emptyList(), "https://www.example.com/x", "").single().name)
    }

    @Test
    fun whatWasSavedIsReadBackAndDamageIsNotFatal() {
        val kept = listOf(Favorite("A", "https://a.com"), Favorite("B", "https://b.com"))
        assertEquals(kept, favoritesOf(Gson().toJson(kept)))
        assertEquals(emptyList<Favorite>(), favoritesOf(""))
        assertEquals(emptyList<Favorite>(), favoritesOf("not json {"))
    }
}
