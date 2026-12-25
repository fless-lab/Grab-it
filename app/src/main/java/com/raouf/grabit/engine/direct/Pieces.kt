package com.raouf.grabit.engine.direct

/** Bytes from [start] up to [end], not included. */
data class Span(val start: Long, val end: Long)

/**
 * The bytes of one file, shared between several connections. The front goes first, so that a film can be watched while
 * it arrives. The end comes second: many films keep their table of contents there. When nothing is left to hand out, a free connection takes over half of what the slowest one still has.
 */
class Pieces(private val total: Long, done: List<Span> = emptyList(), private val pieceBytes: Long = pieceBytesFor(total)) {

    inner class Piece internal constructor(val start: Long, at: Long, end: Long, internal var busy: Boolean = false) {
        /** The next byte to write. */
        var at = at
            internal set
        var end = end
            internal set
        val left get() = synchronized(this@Pieces) { end - at }
    }

    private val endBytes = (total / 40).coerceIn(1L shl 20, 16L shl 20)
    private var endAsked = total < 8 * endBytes

    // Always covers the whole file, in order
    private val pieces = mutableListOf<Piece>()

    init {
        var at = 0L
        done.filter { it.start < it.end }.sortedBy { it.start }.forEach { span ->
            val start = maxOf(span.start, at)
            val end = minOf(span.end, total)
            if (start >= end) return@forEach
            if (start > at) pieces += Piece(at, at, start)
            pieces += Piece(start, end, end)
            at = end
        }
        if (at < total) pieces += Piece(at, at, total)
    }

    /** Something to fetch; null when the other connections have it all in hand. */
    @Synchronized
    fun take(): Piece? {
        val index = pieces.indexOfFirst { !it.busy && it.at < it.end }
        if (index < 0) return takeOver()
        if (!endAsked && pieces.any { it.busy }) {
            endAsked = true
            takeEnd()?.let { return it }
        }
        val piece = pieces[index]
        if (piece.end - piece.at > pieceBytes) {
            val cut = piece.at + pieceBytes
            pieces.add(index + 1, Piece(cut, cut, piece.end))
            piece.end = cut
        }
        piece.busy = true
        return piece
    }

    private fun takeEnd(): Piece? {
        val last = pieces.last()
        if (last.busy || last.at == last.end) return null
        val cut = total - endBytes
        if (last.at < cut) {
            pieces += Piece(cut, cut, total)
            last.end = cut
        }
        return pieces.last().also { it.busy = true }
    }

    private fun takeOver(): Piece? {
        val slowest = pieces.filter { it.busy }.maxByOrNull { it.end - it.at } ?: return null
        val left = slowest.end - slowest.at
        if (left < 2 * SMALLEST) return null
        val cut = slowest.at + left / 2
        val piece = Piece(cut, cut, slowest.end, busy = true)
        slowest.end = cut
        pieces.add(pieces.indexOf(slowest) + 1, piece)
        return piece
    }

    /** How many of the [bytes] that just arrived belong to [piece]: its end may have been given away meanwhile. */
    @Synchronized
    fun wanted(piece: Piece, bytes: Int): Int = minOf(bytes.toLong(), piece.end - piece.at).toInt()

    /** Call once the bytes are written. */
    @Synchronized
    fun advance(piece: Piece, bytes: Int) {
        piece.at += bytes
    }

    /** The connection is done with [piece], complete or not. */
    @Synchronized
    fun release(piece: Piece) {
        piece.busy = false
        joinFinished()
    }

    private fun joinFinished() {
        var i = 1
        while (i < pieces.size) {
            val before = pieces[i - 1]
            val piece = pieces[i]
            if (!before.busy && !piece.busy && before.at == before.end) {
                pieces[i - 1] = Piece(before.start, piece.at, piece.end)
                pieces.removeAt(i)
            } else i++
        }
    }

    @get:Synchronized
    val doneBytes: Long get() = pieces.sumOf { it.at - it.start }

    /** Bytes that are there from the very beginning on, without a hole. */
    @get:Synchronized
    val front: Long get() {
        var at = 0L
        for (piece in pieces) {
            at = piece.at
            if (piece.at < piece.end) break
        }
        return at
    }

    val complete: Boolean get() = doneBytes == total

    @Synchronized
    fun done(): List<Span> {
        val spans = mutableListOf<Span>()
        pieces.filter { it.at > it.start }.forEach { piece ->
            val last = spans.lastOrNull()
            if (last?.end == piece.start) spans[spans.lastIndex] = Span(last.start, piece.at) else spans += Span(piece.start, piece.at)
        }
        return spans
    }

    companion object {
        /** Below this, opening another connection costs more than it brings. */
        const val SMALLEST = 512L * 1024

        fun pieceBytesFor(total: Long): Long = (total / 100).coerceIn(1L shl 20, 16L shl 20)
    }
}
