package com.raouf.grabit.engine.direct

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PiecesTest {

    private val mega = 1L shl 20

    @Test
    fun theFrontGoesFirstThenTheEnd() {
        val pieces = Pieces(10 * mega, pieceBytes = mega)
        assertEquals(listOf(0L, 9 * mega, mega, 2 * mega), List(4) { pieces.take()!!.start })
    }

    @Test
    fun whatIsMissingInTheMiddleComesBeforeTheRest() {
        val pieces = Pieces(10 * mega, listOf(Span(0, mega), Span(2 * mega, 4 * mega)), pieceBytes = 8 * mega)
        assertEquals(3 * mega, pieces.doneBytes)
        assertEquals(mega, pieces.front)
        val hole = pieces.take()!!
        assertEquals(mega to 2 * mega, hole.at to hole.end)
        assertEquals(9 * mega, pieces.take()!!.at)
        assertEquals(4 * mega, pieces.take()!!.at)
    }

    @Test
    fun aFreeConnectionHelpsTheSlowestOne() {
        val pieces = Pieces(4 * mega, pieceBytes = 2 * mega)
        val slow = pieces.take()!!
        val fast = pieces.take()!!
        pieces.advance(fast, (2 * mega).toInt())
        pieces.release(fast)
        val help = pieces.take()!!
        assertEquals(mega to 2 * mega, help.at to help.end)
        assertEquals(mega, slow.end)
        assertEquals(10, pieces.wanted(slow, 10))
        pieces.advance(slow, mega.toInt() - 5)
        assertEquals(5, pieces.wanted(slow, 1000))
    }

    @Test
    fun littleWorkIsNotShared() {
        val pieces = Pieces(mega - 1, pieceBytes = mega)
        pieces.take()
        assertNull(pieces.take())
    }

    @Test
    fun aDroppedPieceIsTakenAgainWhereItStopped() {
        val pieces = Pieces(4 * mega, pieceBytes = mega)
        val piece = pieces.take()!!
        pieces.advance(piece, 1000)
        pieces.release(piece)
        assertEquals(1000L, pieces.take()!!.at)
    }

    @Test
    fun savedSpansOverlappingOrTooLongAreCorrected() {
        val pieces = Pieces(1000, listOf(Span(500, 5000), Span(0, 600), Span(700, 700)))
        assertTrue(pieces.complete)
        assertEquals(listOf(Span(0, 1000)), pieces.done())
    }

    /** Whatever the order and the stops, every byte is fetched once and only once. */
    @Test
    fun everyByteIsFetchedExactlyOnce() {
        repeat(200) { seed ->
            val random = Random(seed)
            val total = random.nextLong(1, 6 * mega)
            val seen = ByteArray(total.toInt())
            var pieces = Pieces(total, pieceBytes = random.nextLong(200_000, mega))
            var hands = mutableListOf<Pieces.Piece>()
            var rounds = 0
            while (!pieces.complete) {
                check(rounds++ < 100_000)
                if (random.nextInt(300) == 0) { // Stopped and started again
                    pieces = Pieces(total, pieces.done(), pieceBytes = 300_000)
                    hands = mutableListOf()
                }
                while (hands.size < 6) hands += pieces.take() ?: break
                val piece = hands.random(random)
                val count = pieces.wanted(piece, random.nextInt(1, 200_000))
                for (i in piece.at until piece.at + count) seen[i.toInt()]++
                pieces.advance(piece, count)
                if (piece.left == 0L || random.nextInt(50) == 0) { pieces.release(piece); hands -= piece }
            }
            assertTrue("seed $seed", seen.all { it == 1.toByte() })
            assertEquals(total, pieces.front)
        }
    }
}
