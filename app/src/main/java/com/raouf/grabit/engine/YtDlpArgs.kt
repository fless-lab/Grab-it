package com.raouf.grabit.engine

import java.io.File

object Formats {
    const val COMPAT_DEFAULT = "bv*+ba/b"
    /** Stereo first: some players and sharing apps mishandle surround sound. */
    const val COMPAT_SORT = "vcodec:h264,res,channels:2,acodec:m4a"
    const val AUDIO = "ba/b"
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
)

object YtDlpArgs {

    fun download(input: ArgsInput): List<String> = buildList {
        // The format is chosen again on every attempt: in the name, it keeps one from continuing another's bytes.
        addAll(listOf("-o", "${input.workDir.path}/${input.id}.%(format_id).80B.%(ext)s"))
        addAll(listOf("--no-playlist", "--continue", "--no-mtime", "--newline"))
        addAll(listOf("--socket-timeout", "20", "--retries", "10", "--fragment-retries", "10"))
        addAll(listOf("--concurrent-fragments", "4"))
        addAll(listOf("--progress-template", PROGRESS_TEMPLATE))
        // --print implies --quiet, which would hide progress and post-processing lines.
        addAll(listOf("--print", "after_move:$FINAL_PATH_PREFIX%(filepath)s", "--no-quiet", "--progress"))
        addAll(format(input.formatId, input.isAudioOnly, input.compatSort))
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
    ): List<String> = buildList {
        addAll(listOf("-J", "--no-playlist", "--no-warnings", "--socket-timeout", "20"))
        addAll(format(formatId, isAudioOnly, compatSort))
        addAll(identity(cookiesPath, userAgent, jsRuntimeArg, referer))
        addAll(source(url, infoFile, cookiesPath))
    }

    private fun source(url: String, infoFile: File?, cookiesPath: String?): List<String> =
        infoFile?.let { listOf("--load-info-json", it.path) }
            ?: listOf("--", if (cookiesPath == null) SiteLinks.withoutAccount(url) else url)

    private fun format(formatId: String, isAudioOnly: Boolean, compatSort: Boolean): List<String> = when {
        isAudioOnly -> listOf("-f", Formats.AUDIO)
        compatSort && formatId.startsWith("bv") -> listOf("-f", formatId, "-S", Formats.COMPAT_SORT)
        else -> listOf("-f", formatId)
    }

    private fun identity(cookiesPath: String?, userAgent: String?, jsRuntimeArg: String?, referer: String?): List<String> = buildList {
        cookiesPath?.let { addAll(listOf("--cookies", it)) }
        userAgent?.let { addAll(listOf("--user-agent", it)) }
        referer?.let { addAll(listOf("--add-headers", "Referer:$it")) }
        jsRuntimeArg?.let { addAll(listOf("--js-runtimes", it)) }
    }
}
