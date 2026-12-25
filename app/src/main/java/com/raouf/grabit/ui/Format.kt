package com.raouf.grabit.ui

import com.raouf.grabit.Words
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.str
import com.raouf.grabit.R

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> str(R.string.gigabytes, "%.2f".format(Words.locale, bytes / (1L shl 30).toDouble()))
    bytes >= 1L shl 20 -> str(R.string.megabytes, "%.1f".format(Words.locale, bytes / (1L shl 20).toDouble()))
    bytes >= 1L shl 10 -> str(R.string.kilobytes, "%.0f".format(Words.locale, bytes / (1L shl 10).toDouble()))
    else -> str(R.string.bytes, bytes)
}

/** For round numbers: "2 MB", not "2.0 MB". */
fun roundSize(bytes: Long): String =
    if (bytes >= 1L shl 20) str(R.string.megabytes, "${bytes shr 20}") else str(R.string.kilobytes, "${bytes shr 10}")

/** "3 h 12 min", "4 min 5 s", "12 s". */
fun formatDuration(seconds: Long): String = when {
    seconds >= 3600 -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
    seconds >= 60 -> "${seconds / 60} min ${seconds % 60} s"
    else -> "$seconds s"
}

/** An estimate: seconds only matter near the end. */
fun formatTimeLeft(seconds: Long): String =
    if (seconds in 60 until 3600) "${(seconds + 59) / 60} min" else formatDuration(seconds)

/** What was asked for, as kept with the download, in the user's language. */
fun qualityName(kept: String): String = when (kept) {
    "", Formats.BEST -> str(R.string.best)
    Formats.MP3 -> str(R.string.audio_mp3)
    else -> kept
}
