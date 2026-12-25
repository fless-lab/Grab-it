package com.raouf.grabit.data.updater

import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.engine.model.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UpdateState(
    val update: AppUpdate,
    /** The window with "Update" and "Later" is open. */
    val asking: Boolean = true,
    val step: UpdateStep = UpdateStep.OFFERED,
    val progress: Float = 0f,
)

enum class UpdateStep { OFFERED, WAITING_FOR_WIFI, DOWNLOADING, READY, FAILED }

/** Fetches and opens the file of a new version. */
interface ApkFiles {
    fun fetch(url: String, version: String, onlyWifi: Boolean): Long
    /** Null when it is gone. */
    fun look(id: Long): ApkState?
    fun remove(id: Long)
    fun install(id: Long)
}

data class ApkState(val step: UpdateStep, val progress: Float)

/**
 * Offers a new version when the app is opened: now, or later. With automatic updates the file is already fetched
 * meanwhile, on Wi-Fi only. Nothing is ever installed without Android asking the user.
 */
class AppUpdater(
    private val installed: String,
    private val latest: suspend () -> AppUpdate?,
    private val prefs: UserPreferences,
    private val files: ApkFiles,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState?>(null)
    val state = _state.asStateFlow()
    private var following: Job? = null
    private var file = NONE
    private var onlyWifi = false
    private var installWhenReady = false

    /** Called each time the app is opened. */
    suspend fun look() {
        if (_state.value != null) return
        val newest = latest()
        val savedVersion = prefs.pendingUpdateVersion.first()
        var saved = prefs.pendingUpdateDownloadId.first().takeIf { it > 0 && savedVersion.isNotBlank() }
        if (saved != null && (!isNewer(savedVersion, installed) || (newest != null && newest.versionName != savedVersion) || files.look(saved).let { it == null || it.step == UpdateStep.FAILED })) {
            files.remove(saved)
            prefs.clearPendingUpdate()
            saved = null
        }
        // Without internet, a file that is already here can still be installed
        val update = newest ?: saved?.let { AppUpdate(savedVersion, "", "") } ?: return
        val (version, until) = prefs.updateLater.first()
        if (version == update.versionName && clock.now() < until) return
        _state.value = UpdateState(update)
        if (saved != null) {
            file = saved
            onlyWifi = true
            follow()
        } else if (prefs.autoUpdate.first()) {
            fetch(wifi = true)
        }
    }

    /** "Update": installs the file, as soon as it is here. */
    suspend fun update() {
        val now = _state.value ?: return
        _state.update { it?.copy(asking = false) }
        if (now.step == UpdateStep.READY) return files.install(file)
        installWhenReady = true
        when (now.step) {
            UpdateStep.OFFERED, UpdateStep.FAILED -> fetch(wifi = false)
            // Asked for now: any network will do
            UpdateStep.WAITING_FOR_WIFI -> if (onlyWifi && now.update.apkUrl.isNotBlank()) {
                files.remove(file)
                fetch(wifi = false)
            }
            else -> Unit
        }
    }

    /** "Later": not a word about this version for a few days. */
    suspend fun later() {
        val now = _state.value ?: return
        prefs.setUpdateLater(now.update.versionName, clock.now() + LATER_MS)
        following?.cancel()
        _state.value = null
    }

    private suspend fun fetch(wifi: Boolean) {
        val update = _state.value?.update ?: return
        onlyWifi = wifi
        file = files.fetch(update.apkUrl, update.versionName, wifi)
        prefs.setPendingUpdate(file, update.versionName)
        follow()
    }

    private fun follow() {
        following?.cancel()
        val id = file
        following = scope.launch {
            while (true) {
                val seen = files.look(id) ?: ApkState(UpdateStep.FAILED, 0f)
                _state.update { it?.copy(step = seen.step, progress = seen.progress) }
                if (seen.step == UpdateStep.FAILED) {
                    installWhenReady = false
                    prefs.clearPendingUpdate()
                    return@launch
                }
                if (seen.step == UpdateStep.READY) {
                    if (installWhenReady) files.install(id)
                    installWhenReady = false
                    return@launch
                }
                delay(POLL_MS)
            }
        }
    }

    private companion object {
        const val NONE = -1L
        const val POLL_MS = 500L
        const val LATER_MS = 3 * 24 * 3_600_000L
    }
}

/** The notes of a release as plain text, in French when they have a "## Français" part and [french] is asked. */
internal fun plainNotes(body: String, french: Boolean): String {
    val lines = body.lines()
    val from = lines.indexOfFirst { it.trim().equals("## Français", ignoreCase = true) }
    val part = when {
        from < 0 -> lines
        french -> lines.drop(from + 1)
        else -> lines.take(from)
    }
    return part.map { line ->
        val text = line.trim().replace("**", "").trimStart('#').trim()
        if (text.startsWith("- ") || text.startsWith("* ")) "• " + text.drop(2) else text
    }.filterNot { it.startsWith("Full Changelog") }.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
}
