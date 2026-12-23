package com.raouf.grabit.ui.lock

import android.os.Bundle
import android.app.Application
import android.app.Activity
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
class AppLock(private val now: () -> Long) : Application.ActivityLifecycleCallbacks {

    @Inject constructor() : this(SystemClock::elapsedRealtime)

    var unlocked by mutableStateOf(false)
        private set
    private var leftAt: Long? = null
    private var visible = 0

    override fun onActivityStarted(activity: Activity) { if (visible++ == 0) onReturn() }
    override fun onActivityStopped(activity: Activity) { if (--visible == 0) onLeave() }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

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
