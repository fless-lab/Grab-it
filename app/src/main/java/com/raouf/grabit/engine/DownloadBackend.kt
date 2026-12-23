package com.raouf.grabit.engine

import com.raouf.grabit.data.db.DownloadEntity
import java.io.File

/** What a backend learned before downloading. [streams] keeps download order. */
data class Prepared(
    val title: String? = null,
    val thumbnail: String? = null,
    val totalBytes: Long? = null,
    val streams: Map<String, Long?> = emptyMap(),
)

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
    fun accepts(url: String): Boolean

    suspend fun prepare(item: DownloadEntity): Prepared

    /** Returns the finished file. [emit] may be called from any thread. */
    suspend fun download(item: DownloadEntity, prepared: Prepared, workDir: File, emit: (BackendEvent) -> Unit): File

    /** Tries to fix the backend itself after an error that suggests it is outdated or broken. */
    suspend fun repair() {}
}
