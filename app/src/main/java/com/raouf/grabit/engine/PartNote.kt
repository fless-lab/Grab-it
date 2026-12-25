package com.raouf.grabit.engine

import com.google.gson.Gson
import com.google.gson.JsonParseException
import java.io.File
import java.io.IOException

/**
 * What a download in progress is made of, in the order it is fetched. Left next to the partial files, so that they can
 * be played before the end.
 */
data class PartNote(
    val durationMs: Long?, val parts: List<Part>,
    /** Where the files grow, when it isn't next to this note. */
    val folder: String? = null,
) {

    data class Part(val format: String, val ext: String, val bytes: Long?)

    fun write(dir: File) {
        try {
            val temp = File(dir, "$NAME.tmp")
            temp.writeText(Gson().toJson(this))
            temp.renameTo(File(dir, NAME))
        } catch (_: IOException) {
            // A full disk. Only used to play before the end.
        }
    }

    /** The files on disk in the order of [parts]; null when one of them hasn't started. */
    fun files(noteDir: File): List<File>? {
        val dir = folder?.let(::File) ?: noteDir
        val present = dir.listFiles().orEmpty().filter {
            !it.name.startsWith(".") && FRAGMENT !in it.name && ".temp." !in it.name && it.name.removeSuffix(PART).substringAfterLast('.') !in OTHERS
        }
        parts.singleOrNull()?.takeIf { it.format == Formats.FILE }?.let { file ->
            val name = "${file.format}.${file.ext}"
            return listOf(name + PART, name).map { File(dir, it) }.firstOrNull { it.isFile }?.let(::listOf)
        }
        // The only file needs no name check: some sites serve videos under made-up extensions.
        if (parts.size == 1) return present.singleOrNull()?.let(::listOf)
        return parts.map { part -> present.find { it.name.removeSuffix(PART).endsWith(".f${part.format}.${part.ext}") } ?: return null }
    }

    companion object {
        const val PART = ".part"
        private const val NAME = ".parts"
        private const val FRAGMENT = ".part-Frag"

        /** Subtitles, notes about fragments, and the sound being converted. */
        private val OTHERS = setOf("srt", "vtt", "ass", "lrc", "ttml", "srv1", "srv2", "srv3", "json3", "ytdl", "mp3")

        fun read(dir: File): PartNote? = try {
            File(dir, NAME).takeIf { it.isFile }?.readText()?.let { Gson().fromJson(it, PartNote::class.java) }
        } catch (_: IOException) {
            null
        } catch (_: JsonParseException) {
            null
        }
    }
}
