package com.raouf.grabit.ui

import java.util.Locale

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.2f GB".format(Locale.getDefault(), bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(Locale.getDefault(), bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(Locale.getDefault(), bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}

/** "3 h 12 min", "4 min 5 s", "12 s". */
fun formatDuration(seconds: Long): String = when {
    seconds >= 3600 -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
    seconds >= 60 -> "${seconds / 60} min ${seconds % 60} s"
    else -> "$seconds s"
}
