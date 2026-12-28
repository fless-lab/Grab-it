package com.raouf.grabit.ui.browser

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TabStoreTest {
    private val store = TabStore(ApplicationProvider.getApplicationContext())
    private val pages = SavedTabs(listOf(SavedTab("https://a.example/x", "A", scroll = 900), SavedTab("https://b.example", "B", desktop = true)), 1)

    @Test
    fun pagesComeBackAsTheyWereLeft() {
        store.write(pages)
        assertEquals(pages, store.read())
    }

    @Test
    fun nothingIsKeptOnceNoPageIsOpen() {
        store.write(pages)
        store.write(SavedTabs(listOf(SavedTab("")), 0))
        assertNull(store.read())
    }

    @Test
    fun emptyTabsAreLeftOutAndThePageInFrontStaysInFront() {
        val found = tabsOf("""{"tabs":[{"url":""},{"url":"https://a.example"},{"url":"https://b.example"}],"current":2}""")!!
        assertEquals("https://b.example", found.tabs[found.current].url)
    }

    @Test
    fun aDamagedFileIsIgnored() {
        listOf("", "{", "[]", "null", """{"tabs":[{}]}""", """{"tabs":[{"url":"file:///etc"}]}""").forEach { assertNull(it, tabsOf(it)) }
    }
}
