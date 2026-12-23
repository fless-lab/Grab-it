package com.raouf.grabit.engine

import java.io.File
import java.io.IOException

/**
 * YouTube makes every client run a long calculation, over ten seconds on a phone. Most of it only depends on a script
 * that changes every few days. yt-dlp can remember that part but leaves it off, because it never deletes old entries:
 * a small plugin turns it on and [prepare] does the deleting.
 */
class EngineCache(private val cacheDir: File, private val pluginRoot: File) {

    private val plugin get() = File(pluginRoot, "grabit/yt_dlp_plugins/extractor/grabit_cache.py")

    /** Options for yt-dlp. Any trouble here only costs speed. */
    fun prepare(now: Long = System.currentTimeMillis()): List<Pair<String, String>> = try {
        if (!plugin.isFile || plugin.readText() != PLUGIN) {
            plugin.parentFile?.mkdirs()
            plugin.writeText(PLUGIN)
        }
        val scripts = File(cacheDir, "challenge-solver").listFiles().orEmpty().sortedByDescending { it.lastModified() }
        scripts.filterIndexed { index, file -> index >= MAX_SCRIPTS || now - file.lastModified() > MAX_AGE_MS }.forEach { it.delete() }
        listOf("--cache-dir" to cacheDir.path, "--plugin-dirs" to pluginRoot.path)
    } catch (_: IOException) {
        listOf("--cache-dir" to cacheDir.path)
    }

    private companion object {
        const val MAX_SCRIPTS = 4 // About 5 MB each
        const val MAX_AGE_MS = 7 * 24 * 3600_000L
        val PLUGIN = """
            from yt_dlp.extractor.youtube.jsc._builtin.ejs import EJSBaseJCP

            EJSBaseJCP._ENABLE_PREPROCESSED_PLAYER_CACHE = True
        """.trimIndent() + "\n"
    }
}
