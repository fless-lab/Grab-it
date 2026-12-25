package com.raouf.grabit.engine

import com.raouf.grabit.domain.model.VideoSource

object FileNaming {

    private const val ROOT = "Grabit"
    private const val MAX_CHARS = 120
    private const val MAX_BYTES = 200
    private val forbidden = Regex("""[\\/:*?"<>|\p{Cntrl}]""")

    fun sanitize(title: String): String =
        truncate(title.replace(forbidden, "_").trim(' ', '.')).trim(' ', '.').ifEmpty { "video" }

    fun uniqueName(base: String, ext: String, exists: (String) -> Boolean): String =
        generateSequence(1) { it + 1 }
            .map { n -> if (n == 1) "$base.$ext" else "$base ($n).$ext" }
            .first { !exists(it) }

    fun subfolderPath(
        pickedTreeName: String?,
        source: VideoSource,
        isAudioOnly: Boolean,
        autoSubfolder: Boolean,
        isMedia: Boolean = true,
    ): List<String> = buildList {
        if (!pickedTreeName.equals(ROOT, ignoreCase = true)) add(ROOT)
        if (autoSubfolder) add(if (!isMedia) "Files" else if (isAudioOnly) "Audio" else source.folder)
    }

    // Filesystems cap names at 255 bytes, which non-Latin titles reach well before 120 characters.
    private fun truncate(name: String): String {
        val out = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < name.length) {
            val codePoint = name.codePointAt(i)
            val chars = Character.charCount(codePoint)
            val size = String(Character.toChars(codePoint)).toByteArray().size
            if (out.length + chars > MAX_CHARS || bytes + size > MAX_BYTES) break
            out.appendCodePoint(codePoint)
            bytes += size
            i += chars
        }
        return out.toString()
    }
}
