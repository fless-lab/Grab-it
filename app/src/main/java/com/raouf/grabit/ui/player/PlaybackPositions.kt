package com.raouf.grabit.ui.player

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject

/** Where each video was left. Keys are hashed: links and file names don't belong in a preferences file. */
class PlaybackPositions @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences("playback_positions", Context.MODE_PRIVATE)

    fun get(source: String): Long = prefs.getString(key(source), null)?.substringBefore('|')?.toLongOrNull() ?: 0L

    /** Barely started and finished videos start from the beginning next time. */
    fun save(source: String, positionMs: Long, durationMs: Long, now: Long = System.currentTimeMillis()) {
        if (durationMs <= 0) return
        val editor = prefs.edit()
        if (positionMs < START_MS || positionMs > durationMs - maxOf(END_MS, durationMs / 50)) {
            editor.remove(key(source))
        } else {
            editor.putString(key(source), "$positionMs|$now")
            val others = prefs.all.filterKeys { it != key(source) }
            others.entries.sortedByDescending { (it.value as? String)?.substringAfter('|')?.toLongOrNull() ?: 0L }
                .drop(MAX_ENTRIES - 1).forEach { editor.remove(it.key) }
        }
        editor.apply()
    }

    fun forget(source: String) = prefs.edit().remove(key(source)).apply()

    private fun key(source: String) = UUID.nameUUIDFromBytes(source.toByteArray()).toString()

    private companion object {
        const val START_MS = 10_000L
        const val END_MS = 5_000L
        const val MAX_ENTRIES = 300
    }
}
