package com.raouf.grabit.ui.lock

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether the app is unlocked. Lives as long as the process, so a rotation does not ask again
 * and a restarted app does.
 */
@Singleton
class AppLock(private val now: () -> Long) {

    @Inject constructor() : this(SystemClock::elapsedRealtime)

    var unlocked by mutableStateOf(false)
        private set
    private var leftAt: Long? = null

    fun unlock() {
        unlocked = true
        leftAt = null
    }

    fun onLeave() {
        if (unlocked) leftAt = now()
    }

    /** Coming back quickly, for example from the share sheet or the folder picker, does not lock. */
    fun onReturn() {
        if (leftAt?.let { now() - it >= GRACE_MS } == true) unlocked = false
        leftAt = null
    }

    private companion object {
        const val GRACE_MS = 30_000L
    }
}
