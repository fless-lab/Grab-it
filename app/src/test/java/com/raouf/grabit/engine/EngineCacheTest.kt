package com.raouf.grabit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EngineCacheTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun oldScriptsAreDeletedAndThePluginIsThere() {
        val now = System.currentTimeMillis()
        val dir = File(tmp.root, "cache/challenge-solver").apply { mkdirs() }
        repeat(6) { File(dir, "$it").apply { writeText("x"); setLastModified(now - it * 1000L) } }
        File(dir, "0").setLastModified(now - 8 * 24 * 3600_000L)
        val options = EngineCache(File(tmp.root, "cache"), File(tmp.root, "plugins")).prepare(now)
        assertEquals(setOf("1", "2", "3", "4"), dir.list()!!.toSet())
        assertEquals(listOf("--cache-dir", "--plugin-dirs"), options.map { it.first })
        assertTrue(File(tmp.root, "plugins/grabit/yt_dlp_plugins/extractor/grabit_cache.py").isFile)
    }
}
