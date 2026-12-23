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
                snapshot(file)?.also { FileOutputStream(file, true).use { out -> out.fd.sync() } }
            } catch (_: IOException) {
                null // Renamed or removed by the downloader in the meantime.
            }
        }
        val kept = read(dir)?.second.orEmpty().filter { old ->
            entries.none { it.name == old.name } && File(dir, old.name).isFile
        }
        try {
            write(dir, entries + kept)
        } catch (_: IOException) {
            // A full disk: the previous record stays valid.
        }
    }

    /** Call before resuming. Without a phone restart only fragmented streams go back to their last record. */
    suspend fun restore(dir: File) = withContext(io) {
        val (boot, entries) = read(dir) ?: (null to emptyList())
        val files = partials(dir).filter { boot != bootId.get() || stateFile(dir, it.name).isFile }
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
        partials(dir).let { left -> write(dir, entries.filter { e -> left.any { it.name == e.name } }) }
    }

    /**
     * Streams made of fragments keep their position in a separate state file. Both must match, so they are
     * read until nothing moves; null when the download is too busy, and the previous record stays valid.
     */
    private suspend fun snapshot(file: File): Entry? {
        val state = stateFile(file.parentFile!!, file.name)
        if (!state.isFile) return Entry(file.name, file.length(), null)
        repeat(STABLE_TRIES) {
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

    private fun read(dir: File): Pair<String, List<Entry>>? {
        val lines = File(dir, RECORD).takeIf { it.isFile }?.readLines()?.takeIf { it.lastOrNull() == END } ?: return null
        return lines.first() to lines.drop(1).dropLast(1).map { line ->
            val (name, size, state) = line.split('\t')
            Entry(name, size.toLong(), state.ifEmpty { null })
        }
    }

    private fun write(dir: File, entries: List<Entry>) {
        val temp = File(dir, "$RECORD.tmp")
        val lines = listOf(bootId.get()) + entries.map { "${it.name}\t${it.size}\t${it.state.orEmpty()}" } + END
        FileOutputStream(temp).use {
            it.write(lines.joinToString("\n").toByteArray())
            it.fd.sync()
        }
        temp.renameTo(File(dir, RECORD))
    }

    private companion object {
        const val RECORD = ".synced"
        const val END = "end"
        const val PART = ".part"
        const val STATE = ".ytdl"
        const val FRAGMENT = ".part-Frag"
        const val STABLE_TRIES = 5
        const val STABLE_MS = 150L
    }
}
