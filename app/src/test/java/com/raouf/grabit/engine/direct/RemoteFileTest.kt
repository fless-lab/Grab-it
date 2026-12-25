package com.raouf.grabit.engine.direct

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteFileTest {

    @get:Rule val folder = TemporaryFolder()

    private fun file(url: String, code: Int = 206, vararg headers: Pair<String, String>) =
        RemoteFile.from(url, url, code) { name -> headers.firstOrNull { it.first.equals(name, true) }?.second }

    @Test
    fun pagesAndStreamsInPiecesAreNotFiles() {
        assertNull(file("https://a.b/film", 200, "Content-Type" to "text/html; charset=utf-8"))
        assertNull(file("https://a.b/x", 200, "Content-Type" to "application/vnd.apple.mpegurl"))
        assertNull(file("https://a.b/x/master.m3u8?t=1", 200, "Content-Type" to "text/plain"))
        assertEquals("a.html", file("https://a.b/x", 200, "Content-Type" to "text/html", "Content-Disposition" to "attachment; filename=a.html")?.name)
    }

    @Test
    fun sizeAndPartsComeFromTheAnswer() {
        val parts = file("https://a.b/big.zip", 206, "Content-Range" to "bytes 0-0/5000000000", "Content-Length" to "1", "ETag" to "\"x1\"")!!
        assertEquals(5_000_000_000L, parts.bytes)
        assertTrue(parts.inParts)
        assertEquals("\"x1\"", parts.version)
        val whole = file("https://a.b/big.zip", 200, "Content-Length" to "300", "ETag" to "W/\"x1\"", "Last-Modified" to "Mon")!!
        assertEquals(300L, whole.bytes)
        assertFalse(whole.inParts)
        assertEquals("Mon", whole.version)
        assertNull(file("https://a.b/big.zip", 206, "Content-Range" to "bytes 0-0/*")!!.bytes)
    }

    @Test
    fun names() {
        fun name(url: String, vararg headers: Pair<String, String>) = file(url, 206, *headers)!!.name
        assertEquals("Été 2026.pdf", name("https://a.b/dl?id=3", "Content-Disposition" to "attachment; filename=\"x.pdf\"; filename*=UTF-8''%C3%89t%C3%A9%202026.pdf"))
        assertEquals("a;b.zip", name("https://a.b/dl", "Content-Disposition" to "attachment; filename=\"a;b.zip\""))
        assertEquals("Été.zip", name("https://a.b/dl", "Content-Disposition" to "attachment; filename=\"${String("Été.zip".toByteArray(), Charsets.ISO_8859_1)}\""))
        assertEquals("passwd.txt", name("https://a.b/dl", "Content-Disposition" to "attachment; filename=\"../../etc/passwd.txt\""))
        assertEquals("mon film+1.mp4", name("https://a.b/x/mon%20film+1.mp4?token=a/b"))
        assertEquals("download.zip", name("https://a.b/download.php?f=1", "Content-Type" to "application/zip"))
        assertEquals("get.bin", name("https://a.b/get.php", "Content-Type" to "application/octet-stream"))
        assertEquals("app.apk", name("https://a.b/app", "Content-Type" to "application/vnd.android.package-archive"))
        assertEquals("x.tar.gz", name("https://a.b/x.tar.gz"))
        assertEquals("a.7z", name("https://a.b/a.7z"))
        assertEquals("version 1.2.zip", name("https://a.b/version%201.2", "Content-Type" to "application/zip"))
    }

    @Test
    fun checksumOfTheWholeFile() {
        val md5 = file("https://a.b/a.zip", 206, "x-goog-hash" to "crc32c=n03x6A==,md5=Ojk9c3dhfxgoKVVHYwFbHQ==")!!.checksum
        assertEquals("MD5" to "3a393d7377617f182829554763015b1d", md5)
        assertNull(file("https://a.b/a.zip", 206, "Content-MD5" to "Ojk9c3dhfxgoKVVHYwFbHQ==")!!.checksum)
    }

    @Test
    fun cookiesOnlyGoToTheirSite() {
        val file = folder.newFile().apply { writeText("# Netscape HTTP Cookie File\n.a.com\tTRUE\t/\tTRUE\t9999999999\tid\t42\n.b.com\tTRUE\t/\tFALSE\t9999999999\tx\t1\n") }
        assertEquals("id=42", DirectBackend.cookiesFor(file, "https://cdn.a.com/f.zip"))
        assertNull(DirectBackend.cookiesFor(file, "http://a.com/f.zip"))
        assertEquals("x=1", DirectBackend.cookiesFor(file, "http://b.com/f.zip"))
        assertNull(DirectBackend.cookiesFor(file, "https://nota.com/f.zip"))
    }
}
