package com.raouf.grabit.engine

import java.io.File

object Formats {
    const val COMPAT_DEFAULT = "bv*+ba/b"
    /** Stereo first: some players and sharing apps mishandle surround sound. */
    const val COMPAT_SORT = "vcodec:h264,res,channels:2,acodec:m4a"
    const val AUDIO = "ba/b"
    /** A file fetched as it is, without looking for a video in it. */
    const val FILE = "file"
    private const val TORRENT = "torrent:"
    fun torrent(index: Int) = "$TORRENT$index"

    /** The number of the file wanted from a torrent. */
    fun torrentFile(formatId: String): Int? = if (formatId.startsWith(TORRENT)) formatId.removePrefix(TORRENT).toIntOrNull() else null

    /** Kept as it is, whatever its kind. */
    fun isFile(formatId: String) = formatId == FILE || torrentFile(formatId) != null

    /** Names kept with a download; [com.raouf.grabit.ui.qualityName] shows them. */
    const val BEST = "Best"
    const val MP3 = "Audio MP3"
    private const val LIMIT = "res:"

    /** The sharpest picture whose short side has at most [lines], or the nearest above when there is none. */
    fun upTo(lines: Int) = "$LIMIT$lines"
    fun isLimit(formatId: String) = formatId.startsWith(LIMIT)
}

const val FINAL_PATH_PREFIX = "GRABIT_FILE|"

data class ArgsInput(
    val url: String,
    val workDir: File,
    val id: Long,
    val formatId: String,
    val isAudioOnly: Boolean,
    val subLangs: String?,
    val cookiesPath: String?,
    val userAgent: String?,
    val compatSort: Boolean,
    val jsRuntimeArg: String?,
    /** Result of an earlier analysis; yt-dlp falls back to the page when it no longer works. */
    val infoFile: File? = null,
    val referer: String? = null,
    /** What the analysis chose, tried before [formatId]. */
    val chosen: String? = null,
    /** Bytes per second, 0 for no limit. */
    val speedLimit: Long = 0,
)

object YtDlpArgs {

    fun download(input: ArgsInput): List<String> = buildList {
        // The format is chosen again on every attempt: in the name, it keeps one from continuing another's bytes.
        addAll(listOf("-o", "${input.workDir.path}/${input.id}.%(format_id).80B.%(ext)s"))
        addAll(listOf("--no-playlist", "--playlist-items", "1", "--continue", "--no-mtime", "--newline"))
        addAll(listOf("--socket-timeout", "20", "--retries", "10", "--fragment-retries", "10"))
        // The limit counts for each connection, so there is only one then
        addAll(if (input.speedLimit > 0) listOf("--limit-rate", "${input.speedLimit}") else listOf("--concurrent-fragments", "4"))
        addAll(listOf("--progress-template", PROGRESS_TEMPLATE))
        // --print implies --quiet, which would hide progress and post-processing lines.
        addAll(listOf("--print", "after_move:$FINAL_PATH_PREFIX%(filepath)s", "--no-quiet", "--progress"))
        addAll(format(input.formatId, input.isAudioOnly, input.compatSort, input.chosen))
        if (input.isAudioOnly) {
            addAll(listOf("-x", "--audio-format", "mp3"))
        } else {
            addAll(listOf("--merge-output-format", "mp4"))
            if (!input.subLangs.isNullOrBlank()) {
                addAll(listOf("--write-subs", "--write-auto-subs", "--embed-subs", "--sub-langs", input.subLangs, "--convert-subs", "srt"))
            }
        }
        addAll(identity(input.cookiesPath, input.userAgent, input.jsRuntimeArg, input.referer))
        addAll(source(input.url, input.infoFile, input.cookiesPath))
    }

    fun infoJson(
        url: String,
        formatId: String,
        isAudioOnly: Boolean,
        compatSort: Boolean,
        cookiesPath: String?,
        userAgent: String?,
        jsRuntimeArg: String?,
        infoFile: File? = null,
        referer: String? = null,
        /** Of a page with several videos. */
        items: String = "1",
    ): List<String> = buildList {
        addAll(listOf("-J", "--no-playlist", "--playlist-items", items, "--no-warnings", "--socket-timeout", "20"))
        addAll(format(formatId, isAudioOnly, compatSort))
        addAll(identity(cookiesPath, userAgent, jsRuntimeArg, referer))
        addAll(source(url, infoFile, cookiesPath))
    }

    private fun source(url: String, infoFile: File?, cookiesPath: String?): List<String> =
        infoFile?.let { listOf("--load-info-json", it.path) }
            ?: listOf("--", if (cookiesPath == null) SiteLinks.withoutAccount(url) else url)

    private fun format(formatId: String, isAudioOnly: Boolean, compatSort: Boolean, chosen: String? = null): List<String> {
        val limited = Formats.isLimit(formatId)
        val asked = if (limited) Formats.COMPAT_DEFAULT else formatId
        val wanted = if (chosen != null) "$chosen/$asked" else asked
        return when {
            isAudioOnly -> listOf("-f", Formats.AUDIO)
            limited -> listOf("-f", wanted, "-S", if (compatSort) "$formatId,${Formats.COMPAT_SORT}" else formatId)
            compatSort && formatId.startsWith("bv") -> listOf("-f", wanted, "-S", Formats.COMPAT_SORT)
            else -> listOf("-f", wanted)
        }
    }

    /** Addresses a player can open, sound and picture possibly apart. Reasonably light: a download may be running too. */
    fun stream(
        url: String, isAudioOnly: Boolean, cookiesPath: String?, userAgent: String?, jsRuntimeArg: String?, infoFile: File?, referer: String?,
    ): List<String> = buildList {
        addAll(listOf("-J", "--no-playlist", "--playlist-items", "1", "--no-warnings", "--socket-timeout", "20"))
        val playable = "[protocol!*=dash]"
        if (isAudioOnly) addAll(listOf("-f", "ba$playable/b$playable"))
        else addAll(listOf("-f", "bv*$playable+ba$playable/b$playable", "-S", "res:720,vcodec:h264,channels:2,acodec:m4a"))
        addAll(identity(cookiesPath, userAgent, jsRuntimeArg, referer))
        addAll(source(url, infoFile, cookiesPath))
    }

    private fun identity(cookiesPath: String?, userAgent: String?, jsRuntimeArg: String?, referer: String?): List<String> = buildList {
        cookiesPath?.let { addAll(listOf("--cookies", it)) }
        userAgent?.let { addAll(listOf("--user-agent", it)) }
        referer?.let { addAll(listOf("--add-headers", "Referer:$it")) }
        jsRuntimeArg?.let { addAll(listOf("--js-runtimes", it)) }
    }
}
