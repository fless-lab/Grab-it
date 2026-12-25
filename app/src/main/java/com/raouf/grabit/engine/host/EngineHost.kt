package com.raouf.grabit.engine.host

import kotlinx.coroutines.delay
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.EngineGate
import com.raouf.grabit.engine.Reconciler
import com.raouf.grabit.engine.model.PhoneState
import com.raouf.grabit.engine.model.DrainResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** What every Android host (job or foreground service) runs while it is alive. */
@Singleton
class EngineHost @Inject constructor(
    private val gate: EngineGate,
    private val reconciler: Reconciler,
    private val engine: DownloadEngine,
    private val dao: DownloadDao,
    private val phone: PhoneState,
    private val notifications: EngineNotifications,
) {
    private val runs = AtomicInteger()

    /** True while newly queued downloads are guaranteed to be picked up without a new host. */
    val isRunning: Boolean get() = runs.get() > 0

    suspend fun run(): DrainResult {
        // Android brings us back now and then until the chosen hours: no need to prepare anything for that
        if (engine.heldByRules()) return DrainResult.WAITING_CONSTRAINT
        return prepareAndDrain()
    }

    private suspend fun prepareAndDrain(): DrainResult = coroutineScope {
        val network = launch { phone.changes.collect { engine.onConditionsChanged() } }
        val hours = launch {
            while (true) {
                delay(HOURS_CHECK_MS)
                engine.onConditionsChanged()
            }
        }
        val display = launch { notifications.showActive(engine.progress) }
        try {
            gate.init()
            reconciler.reconcile()
            var result: DrainResult
            do {
                result = drain()
                // Checked after isRunning turned false: a download queued just before that would otherwise be forgotten.
            } while (result != DrainResult.STOPPED && dao.getQueued().isNotEmpty())
            result
        } finally {
            network.cancel()
            hours.cancel()
            display.cancel()
        }
    }

    private suspend fun drain(): DrainResult {
        runs.incrementAndGet()
        try {
            return engine.drain()
        } finally {
            runs.decrementAndGet()
        }
    }

    private companion object {
        const val HOURS_CHECK_MS = 30_000L
    }
}
