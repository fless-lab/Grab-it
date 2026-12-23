package com.raouf.grabit.engine

import com.raouf.grabit.engine.model.ConnectivityChecker
import com.raouf.grabit.engine.model.EngineSettings
import kotlinx.coroutines.flow.MutableSharedFlow

class FakeSettings(
    var max: Int = 3,
    var wifi: Boolean = false,
    var quality: Boolean = false,
    var lastUpdate: Long = 0,
) : EngineSettings {
    override suspend fun maxConcurrent() = max
    override suspend fun wifiOnly() = wifi
    override suspend fun maxQuality() = quality
    override suspend fun updateChannel() = "stable"
    override suspend fun lastEngineUpdate() = lastUpdate
    override suspend fun setLastEngineUpdate(at: Long) { lastUpdate = at }
}

class FakeConnectivity(var online: Boolean = true, var unmetered: Boolean = true) : ConnectivityChecker {
    override fun isOnline() = online
    override fun isUnmetered() = unmetered
    override val changes = MutableSharedFlow<Unit>()
}

class FakeUpdater(
    var failInit: Boolean = false,
    var onUpdate: suspend () -> UpdateOutcome = { UpdateOutcome.UPDATED },
) : EngineUpdater {
    var updates = 0
    override suspend fun init() { if (failInit) error("init failed") }
    override suspend fun update(channel: String): UpdateOutcome { updates++; return onUpdate() }
    override fun version() = "v$updates"
}
