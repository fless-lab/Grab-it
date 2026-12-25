package com.raouf.grabit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class YtDlpArgsTest {

    private val base = ArgsInput(
        url = "https://example.com/v", workDir = File("/work/7"), id = 7, formatId = Formats.COMPAT_DEFAULT,
        isAudioOnly = false, subLangs = null, cookiesPath = null, userAgent = null, compatSort = true,
        jsRuntimeArg = null,
    )

    private fun List<String>.valueOf(option: String): String? =
        indexOf(option).takeIf { it >= 0 }?.let { this[it + 1] }

    @Test
    fun videoDefaultHasCompatSort() {
        val args = YtDlpArgs.download(base)
        assertEquals("bv*+ba/b", args.valueOf("-f"))
        assertEquals("vcodec:h264,res,channels:2,acodec:m4a", args.valueOf("-S"))
        assertEquals("mp4", args.valueOf("--merge-output-format"))
    }

    @Test
    fun explicitFormatHasNoSort() {
        val args = YtDlpArgs.download(base.copy(formatId = "137+140"))
        assertEquals("137+140", args.valueOf("-f"))
        assertFalse("-S" in args)
        assertFalse("-S" in YtDlpArgs.download(base.copy(compatSort = false)))
    }

    @Test
    fun audioArgs() {
        val args = YtDlpArgs.download(base.copy(isAudioOnly = true))
        assertEquals("ba/b", args.valueOf("-f"))
        assertEquals("mp3", args.valueOf("--audio-format"))
        assertTrue("-x" in args)
        assertFalse("--merge-output-format" in args)
    }

    @Test
    fun subsArgs() {
        val args = YtDlpArgs.download(base.copy(subLangs = "fr,en"))
        assertEquals("fr,en", args.valueOf("--sub-langs"))
        assertTrue(args.containsAll(listOf("--write-subs", "--embed-subs")))
        assertFalse("--sub-langs" in YtDlpArgs.download(base))
    }

    @Test
    fun cookiesAndUa() {
        val args = YtDlpArgs.download(base.copy(cookiesPath = "/c.txt", userAgent = "UA", jsRuntimeArg = "quickjs:/q"))
        assertEquals("/c.txt", args.valueOf("--cookies"))
        assertEquals("UA", args.valueOf("--user-agent"))
        assertEquals("quickjs:/q", args.valueOf("--js-runtimes"))
    }

    @Test
    fun outputTemplateUsesIdNotTitle() =
        assertEquals("/work/7/7.%(format_id).80B.%(ext)s", YtDlpArgs.download(base).valueOf("-o"))

    @Test
    fun noCheckCertificatesAbsent() =
        assertFalse(YtDlpArgs.download(base).any { "no-check-certificate" in it })

    @Test
    fun printsFinalPathAndForcesProgress() {
        val args = YtDlpArgs.download(base)
        assertEquals("after_move:GRABIT_FILE|%(filepath)s", args.valueOf("--print"))
        assertEquals(PROGRESS_TEMPLATE, args.valueOf("--progress-template"))
        assertTrue(args.containsAll(listOf("--progress", "--no-quiet", "--newline", "--continue", "--no-playlist")))
    }

    @Test
    fun fragmentsDownloadInParallel() =
        assertEquals("4", YtDlpArgs.download(base).valueOf("--concurrent-fragments"))

    @Test
    fun urlCannotBeReadAsAnOption() =
        assertEquals(listOf("--", "--exec=x"), YtDlpArgs.download(base.copy(url = "--exec=x")).takeLast(2))

    @Test
    fun aLimitIsAskedAsAnOrderOfPreference() {
        val args = YtDlpArgs.download(base.copy(formatId = Formats.upTo(720), chosen = "140+136"))
        assertEquals("140+136/bv*+ba/b", args.valueOf("-f"))
        assertEquals("res:720,${Formats.COMPAT_SORT}", args.valueOf("-S"))
        assertEquals("res:720", YtDlpArgs.download(base.copy(formatId = Formats.upTo(720), compatSort = false)).valueOf("-S"))
    }

    @Test
    fun onlyOneVideoOfAPageIsTaken() {
        assertEquals("1", YtDlpArgs.download(base).valueOf("--playlist-items"))
        assertEquals("1", YtDlpArgs.infoJson("u", Formats.COMPAT_DEFAULT, false, true, null, null, null).valueOf("--playlist-items"))
    }

    @Test
    fun infoJsonUsesSameFormatSelection() {
        val args = YtDlpArgs.infoJson("u", Formats.COMPAT_DEFAULT, false, true, null, null, null)
        assertEquals("bv*+ba/b", args.valueOf("-f"))
        assertEquals(Formats.COMPAT_SORT, args.valueOf("-S"))
        assertTrue("-J" in args)
    }
}
