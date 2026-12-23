package com.raouf.grabit.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class EngineGateTest {

    private val hour = 3_600_000L
    private val updater = FakeUpdater()
    private val settings = FakeSettings()
    private val gate = EngineGate(updater, settings) { 100 * hour }

    @Test
    fun updateWaitsForActiveDownloads() = runTest {
        gate.init()
        val download = CompletableDeferred<Unit>()
        launch { gate.useEngine { download.await() } }
        runCurrent()
        val update = async { gate.update() }
        runCurrent()
        assertEquals(0, updater.updates)

        var secondEntered = false
        launch { gate.useEngine { secondEntered = true } }
        runCurrent()
        assertTrue("a pending update must not block new downloads", secondEntered)

        download.complete(Unit)
        assertEquals(UpdateOutcome.UPDATED, update.await())
    }

    @Test
    fun newDownloadsWaitDuringUpdate() = runTest {
        gate.init()
        val updating = CompletableDeferred<UpdateOutcome>()
        updater.onUpdate = { updating.await() }
        launch { gate.update() }
        runCurrent()
        var entered = false
        launch { gate.useEngine { entered = true } }
        runCurrent()
        assertFalse(entered)
        updating.complete(UpdateOutcome.UPDATED)
        runCurrent()
        assertTrue(entered)
    }

    @Test
    fun recentUpdateSkipped() = runTest {
        gate.init()
        settings.lastUpdate = 99 * hour
        assertEquals(UpdateOutcome.SKIPPED_RECENT, gate.update())
        assertEquals(UpdateOutcome.UPDATED, gate.update(force = true))
        assertEquals(100 * hour, settings.lastUpdate)
    }

    @Test
    fun failedInitIsVisibleAndRecoverable() = runTest {
        updater.failInit = true
        gate.init()
        assertEquals(false, gate.ready.value)
        val error = runCatching { gate.useEngine { } }.exceptionOrNull()
        assertTrue(error is IOException)

        updater.failInit = false
        gate.update()
        assertEquals(true, gate.ready.value)
    }
}
