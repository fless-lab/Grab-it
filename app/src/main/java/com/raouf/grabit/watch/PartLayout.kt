package com.raouf.grabit.watch

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.SeekPoint

/** How the beginning of a file lets it be played before the rest is there. */
internal sealed interface Layout {
    /** What is needed to find a moment comes first, or isn't needed. The file may say how long and how big it will be. */
    data class Ready(val durationUs: Long? = null, val bytes: Long? = null) : Layout

    /** Made of pieces with no table of contents: [index] finds them. */
    class Pieces(val index: TimeIndex) : Layout

    /** Its table of contents comes at the end. */
    data object NeedsTheEnd : Layout
}

/** Times are those of the file, which don't always begin at zero. */
@OptIn(UnstableApi::class)
internal interface TimeIndex {
    val startUs: Long

    /** Where to read from in order to show [timeUs]. */
    fun pointBefore(timeUs: Long): SeekPoint

    /** Everything before this moment is there. */
    fun endUs(): Long
}

/** Null while too little has arrived to tell. */
internal fun layoutOf(file: Bytes): Layout? {
    val head = file.at(0, 12) ?: return null
    return when {
        head.name(4) in FIRST_BOXES -> mp4Layout(file)
        head.int(0) == EBML -> webmLayout(file)
        head.byte(0) == TsIndex.SYNC -> {
            val next = file.at(TsIndex.PACKET.toLong(), 1) ?: return null
            if (next.byte(0) == TsIndex.SYNC) TsIndex.of(file)?.let(Layout::Pieces) else Layout.NeedsTheEnd
        }
        isSound(head) -> Layout.Ready()
        else -> Layout.NeedsTheEnd
    }
}

private val FIRST_BOXES = setOf("ftyp", "styp", "moov", "free", "skip", "wide", "mdat")
private const val EBML = 0x1A45DFA3
private const val SEGMENT = 0x18538067L
private const val CLUSTER = 0x1F43B675L
private const val CUES = 0x1C53BB6BL

private fun mp4Layout(file: Bytes): Layout? {
    var position = 0L
    var tracks: ByteArray? = null
    var length: Long? = null
    var found = false
    var filmEnd: Long? = null
    while (true) {
        val box = file.boxAt(position) ?: return null
        when (box.name) {
            "moov" -> {
                val moov = file.at(position, box.size.toIntOrMax()) ?: return null
                if (moov.box("mvex") != null) tracks = moov
                length = moov.box("mvhd")?.let(::lengthOf)
                found = true
                if (filmEnd != null) return if (tracks == null) Layout.Ready(length, filmEnd) else Layout.NeedsTheEnd
            }
            "sidx" -> {
                val sidx = file.at(position, box.size.toIntOrMax()) ?: return null
                // One entry only covers the piece that follows
                val entries = sidx.short(if (sidx.byte(8) == 0) 30 else 38)
                if (tracks != null && entries > 1) return Layout.Ready(length)
            }
            "moof" -> return tracks?.let { Layout.Pieces(FragmentIndex(file, it, position)) } ?: Layout.NeedsTheEnd
            "mdat" -> if (tracks == null) when {
                found -> return Layout.Ready(length, (position + box.size).takeIf { box.size >= 8 })
                file.endComesEarly -> filmEnd = position + box.size
                else -> return Layout.NeedsTheEnd
            }
        }
        if (box.size < 8) return Layout.NeedsTheEnd
        position += box.size
    }
}

private fun lengthOf(mvhd: ByteArray): Long? {
    val long = mvhd.byte(8) != 0
    val scale = mvhd.int(if (long) 28 else 20).toLong()
    val units = if (long) mvhd.long(32) else mvhd.int(24).toLong() and 0xFFFFFFFFL
    return (units * 1_000_000 / scale.coerceAtLeast(1)).takeIf { scale > 0 && units in 1..(Long.MAX_VALUE / 1_000_000) }
}

private fun webmLayout(file: Bytes): Layout? {
    var position = 0L
    while (true) {
        val id = file.at(position, 4) ?: return null
        val idLength = id.byte(0).countLeadingZeroBits() - 23
        if (idLength !in 1..4) return Layout.NeedsTheEnd
        val name = (0 until idLength).fold(0L) { all, i -> all shl 8 or id.byte(i).toLong() }
        if (name == CLUSTER) return Layout.NeedsTheEnd
        val first = file.at(position + idLength, 1)?.byte(0) ?: return null
        val sizeLength = first.countLeadingZeroBits() - 23
        if (sizeLength !in 1..8) return Layout.NeedsTheEnd
        val raw = file.at(position + idLength, sizeLength) ?: return null
        val size = raw.indices.fold(0L) { all, i -> all shl 8 or (if (i == 0) raw.byte(0) and (0xFF shr sizeLength) else raw.byte(i)).toLong() }
        position += idLength + sizeLength
        if (name == SEGMENT) continue // Its content follows
        if (name == CUES) return if (position + size <= file.size) Layout.Ready() else null
        position += size
    }
}

private fun isSound(head: ByteArray): Boolean =
    head.name(0).startsWith("ID3") || (head.byte(0) == 0xFF && head.byte(1) and 0xE0 == 0xE0)

/** Movie pieces (`moof`), each with the time it starts at. */
@OptIn(UnstableApi::class)
internal class FragmentIndex(private val file: Bytes, moov: ByteArray, private var next: Long) : TimeIndex {

    private val track: Int
    private val scale: Long
    private val starts = ArrayList<SeekPoint>()

    init {
        val tracks = moov.boxes("trak")
        // The picture leads: sound can start anywhere.
        val main = tracks.find { it.box("mdia")?.box("hdlr")?.name(16) == "vide" } ?: tracks.firstOrNull()
        val id = main?.box("tkhd")
        val clock = main?.box("mdia")?.box("mdhd")
        track = id?.let { it.int(if (it.byte(8) == 0) 20 else 28) } ?: 0
        scale = clock?.let { it.int(if (it.byte(8) == 0) 20 else 28).toLong() }?.takeIf { it > 0 } ?: 1_000
        extend()
    }

    override val startUs: Long @Synchronized get() = starts.firstOrNull()?.timeUs ?: 0

    @Synchronized
    override fun pointBefore(timeUs: Long): SeekPoint {
        extend()
        val found = starts.binarySearchBy(timeUs) { it.timeUs }
        return starts.getOrNull(if (found >= 0) found else (-found - 2).coerceAtLeast(0)) ?: SeekPoint.START
    }

    /** The last piece may still be on its way: only its beginning is certain. */
    @Synchronized
    override fun endUs(): Long {
        extend()
        return starts.lastOrNull()?.timeUs ?: 0
    }

    private fun extend() {
        while (true) {
            val box = file.boxAt(next) ?: return
            if (box.size < 8) return
            if (box.name == "moof") {
                val moof = file.at(next, box.size.toIntOrMax()) ?: return
                startOf(moof)?.takeIf { it > (starts.lastOrNull()?.timeUs ?: -1) }?.let { starts += SeekPoint(it, next) }
            }
            next += box.size
        }
    }

    private fun startOf(moof: ByteArray): Long? {
        val piece = moof.boxes("traf").find { it.box("tfhd")?.int(12) == track } ?: return null
        val time = piece.box("tfdt") ?: return null
        val units = if (time.byte(8) == 0) time.int(12).toLong() and 0xFFFFFFFFL else time.long(12)
        return units / scale * 1_000_000 + units % scale * 1_000_000 / scale
    }
}

/** A broadcast stream: packets of 188 bytes, some of which carry a clock. */
@OptIn(UnstableApi::class)
internal class TsIndex private constructor(private val file: Bytes, private val clockId: Int, override val startUs: Long) : TimeIndex {

    override fun pointBefore(timeUs: Long): SeekPoint {
        // The clock runs a little ahead of what is shown.
        val wanted = timeUs - LEAD_US
        var low = 0L
        var high = file.size / PACKET
        while (high - low > SCAN / 2) {
            val middle = (low + high) / 2
            val clock = clockFrom(middle * PACKET)
            if (clock != null && clock.timeUs <= wanted) low = middle else high = middle
        }
        val clock = clocksIn(low * PACKET).takeWhile { it.timeUs <= wanted }.lastOrNull()
        val position = pictureBefore((clock?.position ?: (low * PACKET)) + PACKET)
        return SeekPoint(if (position == 0L) startUs else timeUs, position)
    }

    override fun endUs(): Long {
        var from = (file.size / PACKET - SCAN).coerceAtLeast(0)
        repeat(BACK_STEPS) {
            clocksIn(from * PACKET).lastOrNull()?.let { return (it.timeUs - LEAD_US).coerceAtLeast(startUs) }
            if (from == 0L) return startUs
            from = (from - SCAN).coerceAtLeast(0)
        }
        return startUs
    }

    private fun clockFrom(position: Long): SeekPoint? {
        repeat(BACK_STEPS) { step -> clocksIn(position + step * SCAN * PACKET).firstOrNull()?.let { return it } }
        return null
    }

    private fun clocksIn(position: Long): List<SeekPoint> = packets(file, position)
        .filter { it.id == clockId }.mapNotNull { packet -> packet.clockUs?.let { SeekPoint(it, packet.position) } }.toList()

    /** A picture that stands on its own: decoding can only begin there. */
    private fun pictureBefore(position: Long): Long {
        var from = position
        repeat(PICTURE_STEPS) {
            if (from <= 0) return 0
            val begin = (from - SCAN * PACKET).coerceAtLeast(0)
            packets(file, begin).filter { it.position < from && it.id == clockId && it.standsAlone }.lastOrNull()?.let { return it.position }
            from = begin
        }
        return position
    }

    private class Packet(val position: Long, val id: Int, val standsAlone: Boolean, val clockUs: Long?)

    companion object {
        const val SYNC = 0x47
        const val PACKET = 188
        private const val SCAN = 1_500L
        private const val BACK_STEPS = 4
        private const val PICTURE_STEPS = 60
        private const val LEAD_US = 700_000L

        fun of(file: Bytes): TsIndex? = (0L until 4L).firstNotNullOfOrNull { step ->
            packets(file, step * SCAN * PACKET).find { it.clockUs != null }
        }?.let { TsIndex(file, it.id, it.clockUs!!) }

        private fun packets(file: Bytes, position: Long): Sequence<Packet> {
            val length = minOf(SCAN * PACKET, file.size - position).toInt() / PACKET * PACKET
            val bytes = (if (length > 0) file.at(position, length) else null) ?: return emptySequence()
            return (0 until length step PACKET).asSequence().filter { bytes.byte(it) == SYNC }.map { at ->
                val extra = bytes.byte(at + 3) and 0x20 != 0 && bytes.byte(at + 4) > 0
                val flags = if (extra) bytes.byte(at + 5) else 0
                val clock = if (flags and 0x10 != 0) (bytes.int(at + 6).toLong() and 0xFFFFFFFFL shl 1) or (bytes.byte(at + 10) shr 7).toLong() else null
                Packet(position + at, bytes.short(at + 1) and 0x1FFF, flags and 0x40 != 0, clock?.let { it * 100 / 9 })
            }
        }
    }
}

private class Box(val name: String, val size: Long)

private fun Bytes.boxAt(position: Long): Box? {
    val head = at(position, 8) ?: return null
    val size = head.int(0).toLong() and 0xFFFFFFFFL
    return Box(head.name(4), if (size == 1L) at(position + 8, 8)?.long(0) ?: return null else size)
}

/** The boxes named [name] directly inside this one, their own header included. */
private fun ByteArray.boxes(name: String): List<ByteArray> = buildList {
    var at = 8
    while (at + 8 <= this@boxes.size) {
        val length = int(at)
        if (length < 8 || length > this@boxes.size - at) return@buildList
        if (name(at + 4) == name) add(copyOfRange(at, at + length))
        at += length
    }
}

private fun ByteArray.box(name: String): ByteArray? = boxes(name).firstOrNull()

private fun ByteArray.byte(at: Int): Int = if (at in indices) this[at].toInt() and 0xFF else 0
private fun ByteArray.short(at: Int): Int = byte(at) shl 8 or byte(at + 1)
private fun ByteArray.int(at: Int): Int = short(at) shl 16 or short(at + 2)
private fun ByteArray.long(at: Int): Long = int(at).toLong() shl 32 or (int(at + 4).toLong() and 0xFFFFFFFFL)
private fun ByteArray.name(at: Int): String = String(CharArray(4) { byte(at + it).toChar() })

/** Too big to be true: treated as not there. */
private fun Long.toIntOrMax(): Int = if (this in 0..MAX_BOX) toInt() else Int.MAX_VALUE
private const val MAX_BOX = 64L * 1024 * 1024
