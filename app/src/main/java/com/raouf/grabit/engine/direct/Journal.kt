package com.raouf.grabit.engine.direct

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.raouf.grabit.engine.BootId
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel

/**
 * Which bytes of [target] are there. What was written survives the end of the app, but not a power cut: after the phone
 * started again, only what had been forced to disk counts.
 */
internal class Journal(private val target: File, private val boot: BootId) {

    private data class Note(
        val boot: String, val bytes: Long?, val version: String?, val done: List<Span>, val synced: List<Span>,
    )

    private val file = File(target.parentFile, NAME)
    private var synced: List<Span> = emptyList()

    /** Empty when [remote] is another file than the one started here. */
    fun read(remote: RemoteFile): List<Span> {
        val note = try {
            file.takeIf { it.isFile && target.isFile }?.readText()?.let { Gson().fromJson(it, Note::class.java) }
        } catch (_: IOException) {
            null
        } catch (_: JsonParseException) {
            null
        }
        if (note == null || note.bytes != remote.bytes || note.version != remote.version) {
            target.delete()
            file.delete()
            return emptyList()
        }
        val length = target.length()
        synced = note.synced
        return (if (note.boot == boot.get()) note.done else note.synced)
            .mapNotNull { span -> Span(span.start, minOf(span.end, length)).takeIf { it.start < it.end } }
    }

    @Synchronized
    fun write(remote: RemoteFile, done: List<Span>) = save(note(remote, done), sync = false)

    @Synchronized
    fun sync(remote: RemoteFile, done: List<Span>, channel: FileChannel) {
        channel.force(true)
        synced = done
        save(note(remote, done), sync = true)
    }

    private fun note(remote: RemoteFile, done: List<Span>) =
        Note(boot.get(), remote.bytes, remote.version, done, synced)

    private fun save(note: Note, sync: Boolean) {
        try {
            val temp = File(file.path + ".tmp")
            FileOutputStream(temp).use {
                it.write(Gson().toJson(note).toByteArray())
                if (sync) it.fd.sync()
            }
            temp.renameTo(file)
        } catch (_: IOException) {
            // A full disk: the previous note stays valid
        }
    }

    companion object {
        private const val NAME = ".pieces"

        /** For a file somebody else writes: only [done] can be read of it. */
        fun publish(target: File, done: List<Span>) {
            try {
                val temp = File(target.parentFile, "$NAME.tmp")
                temp.writeText(Gson().toJson(Note("", null, null, done, emptyList())))
                temp.renameTo(File(target.parentFile, NAME))
            } catch (_: IOException) {
                // Only used to play before the end
            }
        }

        /** The bytes of [target] that are there, in order; null when it is written from start to end. */
        fun doneOf(target: File): List<Span>? = try {
            File(target.parentFile, NAME).takeIf { it.isFile }?.readText()?.let { Gson().fromJson(it, Note::class.java) }?.done
        } catch (_: IOException) {
            null
        } catch (_: JsonParseException) {
            null
        }
    }
}
