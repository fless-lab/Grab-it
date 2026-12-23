package com.raouf.grabit.engine

import com.raouf.grabit.domain.model.VideoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamingTest {

    @Test
    fun sanitizeStripsForbidden() = assertEquals("a_b_c______", FileNaming.sanitize("a/b:c*?\"<>|"))

    @Test
    fun sanitizeEmptyFallsBack() {
        assertEquals("video", FileNaming.sanitize(""))
        assertEquals("video", FileNaming.sanitize(" .. "))
    }

    @Test
    fun sanitizeTruncates120() = assertEquals(120, FileNaming.sanitize("a".repeat(300)).length)

    @Test
    fun sanitizeStaysUnderFilesystemByteLimit() {
        listOf("漢".repeat(300), "🎬".repeat(300)).forEach {
            val name = FileNaming.sanitize(it)
            assertTrue(name.toByteArray().size <= 200)
            assertTrue(it.startsWith(name))
        }
    }

    @Test
    fun sameTitleProducesDistinctFinalNames() {
        assertEquals("T.mp4", FileNaming.uniqueName("T", "mp4") { false })
        assertEquals("T (2).mp4", FileNaming.uniqueName("T", "mp4") { it == "T.mp4" })
        assertEquals("T (3).mp4", FileNaming.uniqueName("T", "mp4") { it in setOf("T.mp4", "T (2).mp4") })
    }

    @Test
    fun pickedGrabitNotDoubled() {
        val expected = listOf(VideoSource.YOUTUBE.folder)
        assertEquals(expected, FileNaming.subfolderPath("Grabit", VideoSource.YOUTUBE, false, true))
        assertEquals(expected, FileNaming.subfolderPath("grabit", VideoSource.YOUTUBE, false, true))
    }

    @Test
    fun otherRootGetsGrabit() {
        val expected = listOf("Grabit", VideoSource.YOUTUBE.folder)
        assertEquals(expected, FileNaming.subfolderPath("Download", VideoSource.YOUTUBE, false, true))
        assertEquals(expected, FileNaming.subfolderPath(null, VideoSource.YOUTUBE, false, true))
    }

    @Test
    fun audioFolder() =
        assertEquals(listOf("Grabit", "Audio"), FileNaming.subfolderPath(null, VideoSource.YOUTUBE, true, true))

    @Test
    fun noAutoSub() =
        assertEquals(listOf("Grabit"), FileNaming.subfolderPath(null, VideoSource.YOUTUBE, false, false))
}
