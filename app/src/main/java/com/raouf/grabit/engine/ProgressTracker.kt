package com.raouf.grabit.engine

const val PROGRESS_PREFIX = "GRABIT|"

const val PROGRESS_TEMPLATE =
    "download:$PROGRESS_PREFIX%(info.format_id)s|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|" +
        "%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s"

/**
 * [streamSizes] must iterate in the order yt-dlp downloads the streams. [shares] says how much of the whole each one is
 * when a size is missing; without it they count the same. Not thread-safe.
 */
class ProgressTracker(streamSizes: Map<String, Long?>, initialDownloaded: Long = 0, private val shares: Map<String, Double> = emptyMap()) {

    private class Stream(val id: String, var size: Long?)

    private val streams = streamSizes.map { (id, size) -> Stream(id, size?.takeIf { it > 0 }) }.toMutableList()
    private val weightedBySize = streams.isNotEmpty() && streams.all { it.size != null }

    var downloadedBytes: Long = initialDownloaded
        private set
    var totalBytes: Long? = knownTotal()
        private set
    var speed: Long? = null
        private set
    var eta: Long? = null
        private set
    var fraction: Float = totalBytes?.let { (initialDownloaded.toDouble() / it).toFloat().coerceIn(0f, 1f) } ?: 0f
        private set

    fun onLine(line: String): Boolean {
        val start = line.indexOf(PROGRESS_PREFIX)
        if (start < 0) return false
        val parts = line.substring(start + PROGRESS_PREFIX.length).trim().split('|')
        if (parts.size < 6) return false
        val id = parts[0]
        val done = number(parts[1]) ?: return false
        if (id == "NA" || id == "None") return false

        var index = streams.indexOfFirst { it.id == id }
        if (index < 0) {
            streams += Stream(id, null)
            index = streams.lastIndex
        }
        val current = streams[index]
        (number(parts[2]) ?: number(parts[3]))?.takeIf { it > 0 }?.let { current.size = maxOf(it, done) }

        val streamFraction = current.size?.let { done.toDouble() / it }?.coerceIn(0.0, 1.0) ?: 0.0
        val overall = if (weightedBySize) {
            val total = streams.sumOf { it.size ?: 0L }.toDouble()
            (streams.take(index).sumOf { it.size ?: 0L } + streamFraction * (current.size ?: 0L)) / total
        } else {
            val parts = streams.map { shares[it.id] ?: 1.0 }
            (parts.take(index).sum() + streamFraction * parts[index]) / parts.sum()
        }

        fraction = maxOf(fraction, overall.toFloat()).coerceIn(0f, 1f)
        downloadedBytes = maxOf(downloadedBytes, streams.take(index).sumOf { it.size ?: 0L } + done)
        totalBytes = knownTotal()
        speed = number(parts[4])
        eta = number(parts[5])
        return true
    }

    private fun knownTotal(): Long? =
        if (streams.isNotEmpty() && streams.all { it.size != null }) streams.sumOf { it.size ?: 0L } else null

    private fun number(raw: String): Long? =
        raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.toLong()
}
