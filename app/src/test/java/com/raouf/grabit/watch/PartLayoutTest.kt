package com.raouf.grabit.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real 10-second videos with a picture that stands on its own every second, cut as if they were still arriving. */
class PartLayoutTest {

    private companion object {
        const val LAST_PIECE_US = 9_046_484L
    }

    private class Cut(private val all: ByteArray, var kept: Int) : Bytes {
        override val size get() = kept.toLong()
        override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
            val count = minOf(length.toLong(), kept - position).toInt()
            if (count <= 0) return 0
            all.copyInto(into, offset, position.toInt(), position.toInt() + count)
            return count
        }
    }

    private fun file(name: String, share: Double = 1.0): Cut {
        val all = javaClass.getResourceAsStream("/watch/$name")!!.readBytes()
        return Cut(all, (all.size * share).toInt())
    }

    private fun index(file: Bytes) = (layoutOf(file) as Layout.Pieces).index

    @Test
    fun filesWithTheirContentsFirstPlayFromTheStart() {
        val whole = file("front.mp4").size
        val ready = layoutOf(file("front.mp4", 0.4)) as Layout.Ready
        assertEquals(10.0, ready.durationUs!! / 1e6, 0.1)
        assertEquals(whole, ready.bytes)
        listOf("sidx.mp4", "front.webm").forEach { assertTrue(it, layoutOf(file(it, 0.4)) is Layout.Ready) }
    }

    @Test
    fun filesWithTheirContentsLastNeedTheEnd() {
        listOf("late.mp4", "late.webm").forEach { assertEquals(it, Layout.NeedsTheEnd, layoutOf(file(it, 0.4))) }
        assertEquals(Layout.NeedsTheEnd, layoutOf(Cut("<html>not a video</html>".toByteArray(), 24)))
    }

    /** The beginning, and [end] bytes at the other side. */
    private class BothSides(private val all: ByteArray, start: Int, private val end: Int) : Bytes {
        private val front = Cut(all, start)
        override val size get() = front.size
        override val endComesEarly get() = true
        override fun has(position: Long, count: Int) = position + count <= size || position >= all.size - end && position + count <= all.size
        override fun read(position: Long, into: ByteArray, offset: Int, length: Int) =
            if (position < size) front.read(position, into, offset, length) else Cut(all, all.size).read(position, into, offset, length)
    }

    @Test
    fun contentsAtTheEndAreEnoughOnceTheyCameEarly() {
        val all = javaClass.getResourceAsStream("/watch/late.mp4")!!.readBytes()
        assertNull("The end isn't there yet", layoutOf(BothSides(all, all.size / 5, 0)))
        val ready = layoutOf(BothSides(all, all.size / 5, all.size / 3)) as Layout.Ready
        assertEquals(10.0, ready.durationUs!! / 1e6, 0.1)
        assertTrue(ready.bytes!! < all.size)
    }

    @Test
    fun tooLittleTellsNothing() {
        listOf("front.mp4", "sidx.mp4", "pieces.mp4", "stream.ts", "front.webm").forEach {
            assertNull(it, layoutOf(file(it).apply { kept = 6 }))
            assertNull(it, layoutOf(file(it).apply { kept = 100 }))
        }
    }

    @Test
    fun soundAloneAlwaysPlays() {
        assertEquals(Layout.Ready(), layoutOf(Cut("ID3".toByteArray() + ByteArray(20), 23)))
        assertEquals(Layout.Ready(), layoutOf(Cut(byteArrayOf(-1, 0xF1.toByte()) + ByteArray(20), 22)))
    }

    @Test
    fun piecesAreFoundByTime() {
        val file = file("pieces.mp4")
        val index = index(file)
        assertEquals(0, index.startUs)
        // The pieces of this file start at 0, then 46 ms after each full second
        listOf(0L to 0L, 1_000_000L to 0L, 1_100_000L to 1_046_484L, 4_300_000L to 4_046_484L, 9_999_000L to LAST_PIECE_US).forEach { (wanted, start) ->
            val found = index.pointBefore(wanted)
            assertEquals("moof", String(file.at(found.position + 4, 4)!!))
            assertEquals(start.toDouble(), found.timeUs.toDouble(), 1_000.0)
        }
        assertEquals(LAST_PIECE_US.toDouble(), index.endUs().toDouble(), 1_000.0)
    }

    @Test
    fun piecesAreNoticedAsTheyArrive() {
        val file = file("pieces.mp4", 0.35)
        val index = index(file)
        val before = index.endUs()
        assertTrue("$before", before in 2_000_000..4_000_000)
        // Further than what is here: the last piece known
        assertEquals(before, index.pointBefore(8_000_000).timeUs)
        file.kept = file("pieces.mp4").kept
        assertEquals(LAST_PIECE_US.toDouble(), index.endUs().toDouble(), 1_000.0)
        assertEquals(8_046_484.0, index.pointBefore(8_100_000).timeUs.toDouble(), 1_000.0)
    }

    @Test
    fun broadcastStreamsAreFoundByTime() {
        val file = file("stream.ts")
        val index = index(file)
        val start = index.startUs
        var last = -1L
        for (second in 0..9) {
            val point = index.pointBefore(start + second * 1_000_000L)
            assertEquals(0, point.position % TsIndex.PACKET)
            assertTrue("$second: ${point.position} after $last", point.position >= last)
            // About as far in the file as in time
            val share = point.position.toDouble() / file.size
            assertTrue("$second: $share", share <= second / 10.0 + 0.05 && share >= second / 10.0 - 0.35)
            last = point.position
        }
        assertTrue(index.endUs() - start in 8_000_000..10_000_000)
        val half = index(file("stream.ts", 0.5))
        assertTrue("${half.endUs() - start}", half.endUs() - start in 3_000_000..5_500_000)
    }

    @Test
    fun jumpsInAStreamLandOnAPictureThatStandsAlone() {
        val file = file("stream.ts")
        val index = index(file)
        val packet = file.at(index.pointBefore(index.startUs + 6_000_000).position, TsIndex.PACKET)
        assertNotNull(packet)
        assertEquals(0x47, packet!![0].toInt())
        assertTrue(packet[3].toInt() and 0x20 != 0 && packet[5].toInt() and 0x40 != 0)
    }
}
