package com.raouf.grabit.engine

import com.raouf.grabit.engine.model.Clock
import com.raouf.grabit.engine.model.EngineSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class UpdateOutcome { UPDATED, ALREADY_UP_TO_DATE, FAILED, SKIPPED_RECENT }

interface EngineUpdater {
    suspend fun init()
    suspend fun update(channel: String): UpdateOutcome
    fun version(): String?
}

/** Lets downloads share yt-dlp while giving updates exclusive access: replacing yt-dlp under a running process breaks it. */
@Singleton
class EngineGate @Inject constructor(
    private val updater: EngineUpdater,
    private val settings: EngineSettings,
    private val clock: Clock,
) {
    private data class Usage(val active: Int = 0, val exclusive: Boolean = false)

    private val usage = MutableStateFlow(Usage())

    private val _ready = MutableStateFlow<Boolean?>(null)
    /** null while initializing, false when initialization failed. */
    val ready: StateFlow<Boolean?> = _ready.asStateFlow()

    private val _version = MutableStateFlow<String?>(null)
    val version: StateFlow<String?> = _version.asStateFlow()

    suspend fun init() {
        if (_ready.value != true) exclusively { initialize() }
    }

    suspend fun <T> useEngine(block: suspend () -> T): T {
        if (ready.first { it != null } == false) throw IOException("yt-dlp failed to initialize")
        enter({ !it.exclusive }) { it.copy(active = it.active + 1) }
        try {
            return block()
        } finally {
            usage.update { it.copy(active = it.active - 1) }
        }
    }

    suspend fun update(force: Boolean = false): UpdateOutcome {
        if (!force && _ready.value == true && isRecent()) return UpdateOutcome.SKIPPED_RECENT
        return exclusively {
            when {
                _ready.value != true && !initialize() -> UpdateOutcome.FAILED
                !force && isRecent() -> UpdateOutcome.SKIPPED_RECENT
                else -> runUpdate()
            }
        }
    }

    private suspend fun runUpdate(): UpdateOutcome {
        val outcome = updater.update(settings.updateChannel())
        if (outcome != UpdateOutcome.FAILED) settings.setLastEngineUpdate(clock.now())
        _version.value = updater.version()
        return outcome
    }

    private suspend fun initialize(): Boolean {
        val ok = try {
            updater.init()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Reported by the updater; surfaced to the UI through [ready].
            false
        }
        if (ok) _version.value = updater.version()
        _ready.value = ok
        return ok
    }

    private suspend fun isRecent() = clock.now() - settings.lastEngineUpdate() < MIN_UPDATE_INTERVAL_MS

    private suspend fun <T> exclusively(block: suspend () -> T): T {
        enter({ it.active == 0 && !it.exclusive }) { it.copy(exclusive = true) }
        try {
            return block()
        } finally {
            usage.update { it.copy(exclusive = false) }
        }
    }

    private suspend fun enter(allowed: (Usage) -> Boolean, change: (Usage) -> Usage) {
        while (true) {
            val current = usage.first(allowed)
            if (usage.compareAndSet(current, change(current))) return
        }
    }

    private companion object {
        const val MIN_UPDATE_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}
