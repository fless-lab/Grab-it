package com.raouf.grabit.engine

import com.raouf.grabit.data.db.DownloadEntity
import java.io.File

/**
 * What a backend learned before downloading. [streams] keeps download order. [note] says how to play the files while
 * they arrive, and [format] what exactly was chosen, in the backend's own words.
 */
data class Prepared(
    val title: String? = null,
    val thumbnail: String? = null,
    val totalBytes: Long? = null,
    val streams: Map<String, Long?> = emptyMap(),
    /** How much of the work each stream is, for when their sizes aren't known. */
    val shares: Map<String, Double> = emptyMap(),
    val note: PartNote? = null,
    val format: String? = null,
    /** Set when a bare link turned out to be a file. */
    val kind: FoundKind? = null,
)

data class FoundKind(val extension: String, val isAudio: Boolean)

sealed interface BackendEvent {
    data class Progress(
        val fraction: Float,
        val downloadedBytes: Long,
        val totalBytes: Long?,
        val speedBytesPerSec: Long?,
        val etaSeconds: Long?,
    ) : BackendEvent

    data object PostProcessing : BackendEvent
}

/**
 * One way of fetching a link. Cancelling the calling coroutine must stop all work promptly and keep partial files in
 * the work dir, so that calling [download] again resumes.
 */
interface DownloadBackend {
    /** May ask the site when the link alone doesn't tell. */
    suspend fun accepts(item: DownloadEntity): Boolean

    suspend fun prepare(item: DownloadEntity): Prepared

    /** Returns the finished file. [emit] may be called from any thread. */
    suspend fun download(item: DownloadEntity, prepared: Prepared, workDir: File, emit: (BackendEvent) -> Unit): File

    /** Tries to fix the backend itself after an error that suggests it is outdated or broken. */
    suspend fun repair() {}
}
