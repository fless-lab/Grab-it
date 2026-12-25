package com.raouf.grabit.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Base64
import kotlin.coroutines.CoroutineContext

/** Changes every time the phone starts. */
fun interface BootId { fun get(): String }

/**
 * Keeps partial downloads trustworthy across a power cut. The size of a partial file survives, but the last
 * bytes behind it may not, and yt-dlp resumes at the file size: the finished video would be silently damaged.
 * [checkpoint] records what is really on disk; [restore] drops everything written after that.
 */
class PartialGuard(private val bootId: BootId, private val io: CoroutineContext = Dispatchers.IO) {

    private data class Entry(val name: String, val size: Long, val state: String?)

    /**
     * [live] while the download runs. Once it was stopped, the bytes and the position of a fragmented stream may
     * not match any more, so the last record made while it ran is kept for those.
     */
    suspend fun checkpoint(dir: File, live: Boolean) = withContext(io) {
        val entries = partials(dir).filter { live || !stateFile(dir, it.name).isFile }.mapNotNull { file ->
            try {
                snapshot(file, STABLE_TRIES)?.also { FileOutputStream(file, true).use { out -> out.fd.sync() } }
            } catch (_: IOException) {
                null // Renamed or removed by the downloader in the meantime.
            }
        }
        try {
            write(dir, entries.withPrevious(dir, RECORD), RECORD, sync = true)
        } catch (_: IOException) {
            // A full disk: the previous record stays valid.
        }
    }

    /**
     * Notes where fragmented streams stand, for a stop without a phone restart. Cheap enough to call every
     * second: nothing is forced to disk.
     */
    suspend fun track(dir: File) = withContext(io) {
        val streams = partials(dir).filter { stateFile(dir, it.name).isFile }
        if (streams.isEmpty()) return@withContext
        try {
            val entries = streams.mapNotNull { snapshot(it, tries = 1) }
            if (entries.isNotEmpty()) write(dir, entries.withPrevious(dir, TRACK), TRACK, sync = false)
        } catch (_: IOException) {
            // Renamed by the downloader in the meantime, or a full disk: the previous note stays valid.
        }
    }

    /** Notes which start of the phone the first bytes belong to: without it, a stop before the first checkpoint would lose them. */
    suspend fun begin(dir: File) = withContext(io) {
        try {
            if (read(dir, RECORD)?.first != bootId.get()) write(dir, emptyList(), RECORD, sync = false)
        } catch (_: IOException) {
            // A full disk: the download itself will say so
        }
    }

    /** Call before resuming. Without a phone restart only fragmented streams go back to their last record. */
    suspend fun restore(dir: File) = withContext(io) {
        // Everything written since the phone started is still there; before that, only what was forced to disk.
        val sameBoot = read(dir, RECORD)?.first == bootId.get() || read(dir, TRACK)?.first == bootId.get()
        val entries = read(dir, if (sameBoot) TRACK else RECORD)?.second.orEmpty()
        val files = partials(dir).filter { !sameBoot || stateFile(dir, it.name).isFile }
        if (files.isEmpty()) return@withContext

        dir.listFiles().orEmpty()
            .filter { fragment -> FRAGMENT in fragment.name && files.any { fragment.name.startsWith(it.name) } }
            .forEach { it.delete() }
        files.forEach { file ->
            // A stream that was completed after the last checkpoint lost its .part suffix.
            val entry = entries.find { it.name == file.name } ?: entries.find { it.name == "${file.name}$PART" }
            val state = stateFile(dir, entry?.name ?: file.name)
            if (entry == null || file.length() < entry.size || (state.exists() && entry.state == null)) {
                file.delete()
                state.delete()
                return@forEach
            }
            if (file.length() > entry.size) RandomAccessFile(file, "rw").use { it.setLength(entry.size) }
            entry.state?.let { state.writeBytes(Base64.getDecoder().decode(it)) }
            if (entry.name != file.name) file.renameTo(File(dir, entry.name))
        }
        // Trimming goes back to bytes that are on disk, so the record stays true for the current start.
        if (!sameBoot) {
            val left = entries.filter { File(dir, it.name).isFile }
            write(dir, left, TRACK, sync = true)
            write(dir, left, RECORD, sync = true)
        }
    }

    /**
     * Streams made of fragments keep their position in a separate state file. Both must match, so they are
     * read until nothing moves; null when the download is too busy, and the previous record stays valid.
     */
    private suspend fun snapshot(file: File, tries: Int): Entry? {
        val state = stateFile(file.parentFile!!, file.name)
        if (!state.isFile) return Entry(file.name, file.length(), null)
        repeat(tries) {
            val before = state.readBytes() to file.length()
            delay(STABLE_MS)
            if (state.isFile && state.readBytes().contentEquals(before.first) && file.length() == before.second) {
                return Entry(file.name, before.second, Base64.getEncoder().encodeToString(before.first))
            }
        }
        return null
    }

    private fun stateFile(dir: File, name: String) = File(dir, name.removeSuffix(PART) + STATE)

    private fun partials(dir: File) = dir.listFiles().orEmpty().filter {
        it.isFile && !it.name.startsWith(".") && FRAGMENT !in it.name && !it.name.endsWith(STATE)
    }

    private fun List<Entry>.withPrevious(dir: File, record: String): List<Entry> =
        this + read(dir, record)?.second.orEmpty().filter { old -> none { it.name == old.name } && File(dir, old.name).isFile }

    private fun read(dir: File, record: String): Pair<String, List<Entry>>? {
        val lines = File(dir, record).takeIf { it.isFile }?.readLines()?.takeIf { it.lastOrNull() == END } ?: return null
        return lines.first() to lines.drop(1).dropLast(1).map { line ->
            val (name, size, state) = line.split('\t')
            Entry(name, size.toLong(), state.ifEmpty { null })
        }
    }

    private fun write(dir: File, entries: List<Entry>, record: String, sync: Boolean) {
        val temp = File(dir, "$record.tmp")
        val lines = listOf(bootId.get()) + entries.map { "${it.name}\t${it.size}\t${it.state.orEmpty()}" } + END
        FileOutputStream(temp).use {
            it.write(lines.joinToString("\n").toByteArray())
            if (sync) it.fd.sync()
        }
        temp.renameTo(File(dir, record))
    }

    private companion object {
        const val RECORD = ".synced"
        const val TRACK = ".position"
        const val END = "end"
        const val PART = ".part"
        const val STATE = ".ytdl"
        const val FRAGMENT = ".part-Frag"
        const val STABLE_TRIES = 5
        const val STABLE_MS = 100L
    }
}
