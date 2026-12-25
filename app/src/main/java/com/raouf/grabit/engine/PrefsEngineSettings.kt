package com.raouf.grabit.engine

import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.engine.model.EngineSettings
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class PrefsEngineSettings @Inject constructor(private val prefs: UserPreferences) : EngineSettings {
    override suspend fun maxConcurrent() = prefs.maxConcurrent.first()
    override suspend fun wifiOnly() = prefs.wifiOnly.first()
    override suspend fun chargingOnly() = prefs.chargingOnly.first()
    override suspend fun hours() = prefs.hours.first().takeIf { prefs.hoursOn.first() }
    override suspend fun speedLimit() = prefs.speedLimit.first()
    override suspend fun maxQuality() = prefs.maxQuality.first()
    override suspend fun updateChannel() = prefs.ytdlpChannel.first()
    override suspend fun lastEngineUpdate() = prefs.lastEngineUpdate.first()
    override suspend fun setLastEngineUpdate(at: Long) = prefs.setLastEngineUpdate(at)
}
