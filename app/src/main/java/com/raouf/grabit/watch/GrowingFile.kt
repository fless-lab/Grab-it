package com.raouf.grabit.watch

import com.raouf.grabit.engine.PartNote
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Reads anywhere in the bytes present so far. */
internal interface Bytes {
    val size: Long

    /** Returns how many bytes were read, 0 when there are none at [position] yet. */
    fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int

    /** Exactly [count] bytes, or null while they aren't all there. */
    fun at(position: Long, count: Int): ByteArray? {
        if (count < 0 || position < 0 || position + count > size) return null
        val bytes = ByteArray(count)
        var done = 0
        while (done < count) {
            val read = read(position + done, bytes, done, count - done)
            if (read <= 0) return null
            done += read
        }
        return bytes
    }
}

/**
 * A file a download is still writing. It stays open, so it can be read to its end even after the download renamed it,
 * merged it and removed it.
 */
internal class GrowingFile(file: File) : Bytes, Closeable {

    private val part = file.takeIf { it.name.endsWith(PartNote.PART) }
    private val finished = File(file.path.removeSuffix(PartNote.PART))
    private val access = try {
        RandomAccessFile(file, "r")
    } catch (e: IOException) {
        if (part == null) throw e
        RandomAccessFile(finished, "r") // Renamed since it was listed
    }
    private var closed = false

    /** Set once the download said it has everything, whatever became of the file since. */
    @Volatile var arrived = false

    /** Nothing more will be written. */
    val complete: Boolean get() = arrived || part == null || finished.isFile

    /** The download threw this file away: what it writes now is elsewhere. */
    val lost: Boolean get() = !complete && part?.isFile != true

    override val size: Long @Synchronized get() = if (closed) 0 else access.length()

    @Synchronized
    override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        if (closed) throw IOException("Closed")
        if (position >= access.length()) return 0
        access.seek(position)
        return access.read(into, offset, length).coerceAtLeast(0)
    }

    @Synchronized
    override fun close() {
        closed = true
        access.close()
    }
}
