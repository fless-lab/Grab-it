package com.raouf.grabit.ui

import com.raouf.grabit.ui.browser.addressFor
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserAddressTest {

    private fun search(words: String) = "https://www.google.com/search?q=$words"

    @Test fun addressesAreOpened() {
        assertEquals("https://youtube.com", addressFor(" youtube.com "))
        assertEquals("https://m.example.co.uk/a?b=c#d", addressFor("m.example.co.uk/a?b=c#d"))
        assertEquals("https://example.com:8443/x", addressFor("example.com:8443/x"))
        assertEquals("https://example.com?q=1.5", addressFor("example.com?q=1.5"))
        assertEquals("https://münchen.de", addressFor("münchen.de"))
        assertEquals("HTTP://example.com/a b", addressFor("HTTP://example.com/a b"))
    }

    @Test fun homeDevicesAreOpenedWithoutASecureConnection() {
        assertEquals("http://192.168.1.10:8096/web", addressFor("192.168.1.10:8096/web"))
        assertEquals("http://localhost:3000", addressFor("localhost:3000"))
    }

    @Test fun wordsAreSearched() {
        assertEquals(search("chat+dr%C3%B4le"), addressFor("chat drôle"))
        assertEquals(search("3.5"), addressFor("3.5"))
        assertEquals(search("youtube"), addressFor("youtube"))
        assertEquals(search("what+is+example.com"), addressFor("what is example.com"))
        assertEquals(search("c%2B%2B"), addressFor("c++"))
        assertEquals(search("e.g."), addressFor("e.g."))
    }
}
