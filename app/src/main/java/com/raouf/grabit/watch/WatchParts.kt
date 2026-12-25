package com.raouf.grabit.watch

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingSeekMap
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekMap.SeekPoints
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import com.raouf.grabit.engine.PartNote
import java.io.Closeable
import java.io.File
import java.io.IOException

/** Whether a download can be played before its end. */
internal sealed interface Opening {
    data object TooEarly : Opening
    data object Impossible : Opening
    class Ready(val parts: WatchParts) : Opening
}

/** The picture and the sound of a download in progress, one file or two. */
internal class WatchParts(val all: List<WatchPart>) : Closeable {

    /** Everything before this moment can be played now; null when all of it can. */
    fun availableMs(): Long? = all.mapNotNull { it.availableUs() }.minOrNull()?.div(1_000)

    /** The download said it has everything. */
    fun arrived() = all.forEach { it.file.arrived = true }

    override fun close() = all.forEach { it.file.close() }

    companion object {
        /** Reads the disk. */
        fun open(dir: File): Opening {
            val note = PartNote.read(dir) ?: return Opening.TooEarly
            val files = note.files(dir) ?: return Opening.TooEarly
            val opened = ArrayList<WatchPart>()
            var result: Opening = Opening.TooEarly
            try {
                for ((file, part) in files.zip(note.parts)) {
                    val growing = GrowingFile(file)
                    val layout = layoutOf(growing).also { if (it == null || it == Layout.NeedsTheEnd) growing.close() }
                    if (layout == Layout.NeedsTheEnd && !growing.complete) result = Opening.Impossible
                    if (layout == null || layout == Layout.NeedsTheEnd) return result
                    opened += WatchPart(growing, layout, note.durationMs?.times(1_000), part.bytes)
                }
                // The picture leads when there are two: it is fetched last, and its length is the length of the film.
                result = Opening.Ready(WatchParts(opened.reversed()))
            } catch (_: IOException) {
                // Renamed or removed meanwhile
            } finally {
                if (result !is Opening.Ready) opened.forEach { it.file.close() }
            }
            return result
        }
    }
}

@OptIn(UnstableApi::class)
internal class WatchPart(val file: GrowingFile, layout: Layout, knownDurationUs: Long?, knownBytes: Long?) {

    private val ready = layout as? Layout.Ready
    val durationUs: Long? = knownDurationUs ?: ready?.durationUs
    private val expectedBytes = ready?.bytes ?: knownBytes

    val index: TimeIndex? = (layout as? Layout.Pieces)?.index

    /** The file's own table of contents, once the player has read it. */
    @Volatile var contents: SeekMap? = null

    fun availableUs(): Long? {
        if (file.complete) return null
        index?.let { return it.endUs() - it.startUs }
        val size = file.size
        val map = contents?.takeIf { it.isSeekable && it.durationUs != C.TIME_UNSET }
        if (map == null) {
            // Not opened yet: an estimate is enough to decide whether to begin
            val duration = durationUs ?: return if (size > UNKNOWN_START_BYTES) UNKNOWN_START_US else 0
            return expectedBytes?.takeIf { it > 0 }?.let { (duration * (size.toDouble() / it).coerceIn(0.0, 1.0)).toLong() }
                ?: if (size > UNKNOWN_START_BYTES) UNKNOWN_START_US else 0
        }
        var low = 0L
        var high = map.durationUs
        while (high - low > 200_000) {
            val middle = (low + high) / 2
            if (map.getSeekPoints(middle).first.position < size) low = middle else high = middle
        }
        // The piece around that moment may be cut short: only what comes before it is certain.
        return map.getSeekPoints(low).first.timeUs
    }

    /** Media3's own readers, told where things are when the file itself doesn't say. */
    fun extractors() = ExtractorsFactory {
        DefaultExtractorsFactory().setConstantBitrateSeekingAlwaysEnabled(true)
            .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
            .createExtractors().map { PartExtractor(it, this) }.toTypedArray()
    }

    private companion object {
        const val UNKNOWN_START_BYTES = 1_000_000L
        const val UNKNOWN_START_US = 5_000_000L
    }
}

@OptIn(UnstableApi::class)
private class PartExtractor(private val inner: Extractor, private val part: WatchPart) : Extractor by inner {

    override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation

    override fun init(output: ExtractorOutput) = inner.init(object : ExtractorOutput by output {
        override fun track(id: Int, type: Int): TrackOutput {
            val shift = part.index?.takeIf { it is FragmentIndex }?.startUs ?: 0
            return output.track(id, type).let { if (shift == 0L) it else ShiftedTrack(it, shift) }
        }

        override fun seekMap(seekMap: SeekMap) {
            val map = part.index?.let { PiecesMap(it, part.durationUs ?: seekMap.durationUs) } ?: TimedMap(seekMap, part.durationUs)
            part.contents = map
            output.seekMap(map)
        }
    })
}

/** The film begins at zero, whatever time its first piece was cut at. */
@OptIn(UnstableApi::class)
private class ShiftedTrack(private val inner: TrackOutput, private val shiftUs: Long) : TrackOutput {
    override fun format(format: Format) = inner.format(format)
    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int) =
        inner.sampleData(input, length, allowEndOfInput, sampleDataPart)
    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = inner.sampleData(data, length, sampleDataPart)
    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) =
        inner.sampleMetadata(timeUs - shiftUs, flags, size, offset, cryptoData)
}

@OptIn(UnstableApi::class)
private class PiecesMap(private val index: TimeIndex, private val duration: Long) : SeekMap {
    override fun isSeekable() = true
    override fun getDurationUs() = duration
    override fun getSeekPoints(timeUs: Long): SeekPoints =
        index.pointBefore(timeUs + index.startUs).let { SeekPoints(SeekPoint((it.timeUs - index.startUs).coerceAtLeast(0), it.position)) }
}

/** Without the end of the file its length can be missing; the site gave it. */
@OptIn(UnstableApi::class)
private class TimedMap(map: SeekMap, private val duration: Long?) : ForwardingSeekMap(map) {
    override fun getDurationUs(): Long = super.getDurationUs().takeIf { it != C.TIME_UNSET } ?: duration ?: C.TIME_UNSET
}
