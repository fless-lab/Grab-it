package com.raouf.grabit.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTrackerTest {

    private val eps = 0.0001f
    private val twoStreams = linkedMapOf<String, Long?>("137" to 900L, "140" to 100L)

    @Test
    fun singleStreamFraction() {
        val t = ProgressTracker(mapOf("18" to 1000L))
        assertTrue(t.onLine("GRABIT|18|250|1000|NA|100.0|7"))
        assertEquals(0.25f, t.fraction, eps)
        assertEquals(100L, t.speed)
        assertEquals(7L, t.eta)
        assertEquals(250L, t.downloadedBytes)
    }

    @Test
    fun twoStreamsWeightedBySize() {
        val t = ProgressTracker(twoStreams)
        t.onLine("GRABIT|137|900|900|NA|NA|NA")
        assertEquals(0.9f, t.fraction, eps)
        t.onLine("GRABIT|140|50|100|NA|NA|NA")
        assertEquals(0.95f, t.fraction, eps)
        assertEquals(950L, t.downloadedBytes)
        assertEquals(1000L, t.totalBytes)
        assertNull(t.speed)
    }

    @Test
    fun resumeDuringSecondStreamKeepsProgress() {
        val t = ProgressTracker(twoStreams, initialDownloaded = 950)
        assertEquals(0.95f, t.fraction, eps)
        t.onLine("GRABIT|140|60|100|NA|10|4")
        assertEquals(0.96f, t.fraction, eps)

        val withoutInitial = ProgressTracker(twoStreams)
        withoutInitial.onLine("GRABIT|140|60|100|NA|10|4")
        assertTrue(withoutInitial.fraction >= 0.9f)
    }

    @Test
    fun unknownSizesFallBackToEqualWeights() {
        val t = ProgressTracker(linkedMapOf("a" to null, "b" to null))
        t.onLine("GRABIT|a|50|100|NA|NA|NA")
        assertEquals(0.25f, t.fraction, eps)
        assertNull(t.totalBytes)
    }

    @Test
    fun estimateIsUsedWhenTotalMissing() {
        val t = ProgressTracker(emptyMap())
        t.onLine("GRABIT|hls-720|50|NA|200.0|None|None")
        assertEquals(0.25f, t.fraction, eps)
    }

    @Test
    fun neverDecreasesNorExceedsOne() {
        val t = ProgressTracker(mapOf("hls" to null))
        var previous = 0f
        listOf("50|NA|100", "60|NA|300", "400|NA|300", "10|NA|300").forEach {
            t.onLine("GRABIT|hls|$it|NA|NA")
            assertTrue(t.fraction in previous..1f)
            previous = t.fraction
        }
    }

    @Test
    fun nonProgressLineIgnored() {
        val t = ProgressTracker(emptyMap())
        assertFalse(t.onLine("[download] Destination: x"))
        assertFalse(t.onLine("GRABIT|NA|5|10|NA|NA|NA"))
        assertFalse(t.onLine("GRABIT|18|NA|NA|NA|NA|NA"))
    }

    @Test
    fun soundDoesNotCountAsMuchAsThePictureWhenSizesAreUnknown() {
        val tracker = ProgressTracker(mapOf("s" to null, "p" to null), shares = mapOf("s" to 0.1, "p" to 0.9))
        tracker.onLine("GRABIT|s|100|100|NA|10|0")
        assertEquals(0.1f, tracker.fraction, 0.001f)
        tracker.onLine("GRABIT|p|50|NA|100|10|0")
        assertEquals(0.55f, tracker.fraction, 0.001f)
    }
}
