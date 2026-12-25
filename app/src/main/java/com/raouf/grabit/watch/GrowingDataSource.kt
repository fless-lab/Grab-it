package com.raouf.grabit.watch

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.InterruptedIOException

/** Feeds the player from a [GrowingFile]. At the end of what has arrived it waits for more instead of ending. */
@OptIn(UnstableApi::class)
internal class GrowingDataSource(private val file: GrowingFile) : BaseDataSource(false) {

    private var spec: DataSpec? = null
    private var position = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        spec = dataSpec
        position = dataSpec.position
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        var lost = 0
        while (true) {
            // Asked before reading: the last bytes may arrive in between.
            val complete = file.complete
            val read = file.read(position, buffer, offset, length)
            if (read > 0) {
                position += read
                bytesTransferred(read)
                return read
            }
            if (complete) return C.RESULT_END_OF_INPUT
            // Between its merge and the news of it, a finished file looks like a lost one.
            if (file.lost) { if (++lost * POLL_MS > LOST_AFTER_MS) throw IOException("The download started over") } else lost = 0
            try {
                Thread.sleep(POLL_MS)
            } catch (_: InterruptedException) {
                throw InterruptedIOException()
            }
        }
    }

    override fun getUri(): Uri? = spec?.uri

    override fun close() {
        if (spec != null) {
            spec = null
            transferEnded()
        }
    }

    private companion object {
        const val POLL_MS = 100L
        const val LOST_AFTER_MS = 3_000L
    }
}
