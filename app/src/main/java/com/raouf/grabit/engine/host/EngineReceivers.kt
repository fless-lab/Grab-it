package com.raouf.grabit.engine.host

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.raouf.grabit.engine.DownloadEngine
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Buttons of the download notifications. */
@AndroidEntryPoint
class EngineActionReceiver : BroadcastReceiver() {

    @Inject lateinit var engine: DownloadEngine
    @Inject lateinit var scheduler: DownloadScheduler
    @Inject lateinit var notifications: EngineNotifications
    @Inject lateinit var hoursAlarm: HoursAlarm

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val action = intent.action
        async {
            when (action) {
                HOURS -> {
                    hoursAlarm.rings.tryEmit(Unit)
                    scheduler.kick()
                }
                PAUSE -> engine.pause(id)
                CANCEL -> engine.cancel(id)
                RETRY -> {
                    notifications.clearResult(id)
                    engine.retry(id)
                    scheduler.kick()
                }
            }
        }
    }

    companion object {
        const val HOURS = "com.raouf.grabit.engine.HOURS"
        const val PAUSE = "com.raouf.grabit.engine.PAUSE"
        const val CANCEL = "com.raouf.grabit.engine.CANCEL"
        const val RETRY = "com.raouf.grabit.engine.RETRY"
        const val EXTRA_ID = "id"
    }
}

/** Before Android 14 nothing survives a reboot by itself; later versions keep the persisted job. */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var scheduler: DownloadScheduler

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) async { scheduler.kick() }
    }
}

private fun BroadcastReceiver.async(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}
