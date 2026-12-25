package com.raouf.grabit.data.updater

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.raouf.grabit.data.prefs.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppUpdaterTest {
    private class Files : ApkFiles {
        val states = mutableMapOf<Long, ApkState>()
        val onlyWifi = mutableListOf<Boolean>()
        val installed = mutableListOf<Long>()
        val removed = mutableListOf<Long>()
        var first = ApkState(UpdateStep.DOWNLOADING, 0f)
        override fun fetch(url: String, version: String, onlyWifi: Boolean): Long {
            this.onlyWifi += onlyWifi
            val id = this.onlyWifi.size.toLong()
            states[id] = first
            return id
        }
        override fun look(id: Long) = states[id]
        override fun remove(id: Long) { removed += id; states -= id }
        override fun install(id: Long) { installed += id }
    }

    private val prefs = UserPreferences(ApplicationProvider.getApplicationContext<Context>())
    private val files = Files()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var time = 1_000_000L
    private var newest: AppUpdate? = AppUpdate("2.1.0", "https://e.com/a.apk", "", 68)
    private fun updater() = AppUpdater("2.0.0", { newest }, prefs, files, { time }, scope)
    private suspend fun AppUpdater.until(step: UpdateStep) = withTimeout(5_000) { state.first { it?.step == step } }

    @Before
    fun clean() = runBlocking {
        prefs.clearPendingUpdate()
        prefs.setUpdateLater("", 0)
        prefs.setAutoUpdate(true)
    }

    @After
    fun stop() = scope.cancel()

    @Test
    fun withAutomaticUpdatesTheFileComesOnWifiOnlyAndTheUserIsStillAsked() = runBlocking {
        val updater = updater()
        updater.look()
        assertEquals(listOf(true), files.onlyWifi)
        files.states[1] = ApkState(UpdateStep.READY, 1f)
        assertTrue(updater.until(UpdateStep.READY)!!.asking)
        assertTrue(files.installed.isEmpty())
        updater.update()
        assertEquals(listOf(1L), files.installed)
    }

    @Test
    fun withoutThemNothingIsFetchedBeforeTheUserSaysYes() = runBlocking {
        prefs.setAutoUpdate(false)
        val updater = updater()
        updater.look()
        assertTrue(files.onlyWifi.isEmpty())
        updater.update()
        assertEquals(listOf(false), files.onlyWifi)
        assertFalse(updater.state.value!!.asking)
        files.states[1] = ApkState(UpdateStep.READY, 1f)
        updater.until(UpdateStep.READY)
        withTimeout(5_000) { while (files.installed.isEmpty()) kotlinx.coroutines.delay(20) }
        assertEquals(listOf(1L), files.installed)
    }

    @Test
    fun yesDoesNotWaitForWifi() = runBlocking {
        files.first = ApkState(UpdateStep.WAITING_FOR_WIFI, 0f)
        val updater = updater()
        updater.look()
        updater.until(UpdateStep.WAITING_FOR_WIFI)
        files.first = ApkState(UpdateStep.DOWNLOADING, 0f)
        updater.update()
        assertEquals(listOf(true, false), files.onlyWifi)
        assertEquals(listOf(1L), files.removed)
    }

    @Test
    fun laterIsRespectedForThreeDaysButNotForTheNextVersion() = runBlocking {
        val updater = updater()
        updater.look()
        updater.later()
        assertNull(updater.state.value)
        time += 2 * 24 * 3_600_000L
        updater.look()
        assertNull(updater.state.value)
        newest = AppUpdate("2.2.0", "https://e.com/b.apk", "")
        updater.look()
        assertEquals("2.2.0", updater.state.value!!.update.versionName)
        updater.later()
        time += 4 * 24 * 3_600_000L
        updater.look()
        assertEquals("2.2.0", updater.state.value!!.update.versionName)
    }

    @Test
    fun aFileAlreadyHereIsOfferedWithoutInternetAndNotFetchedAgain() = runBlocking {
        files.states[7] = ApkState(UpdateStep.READY, 1f)
        prefs.setPendingUpdate(7, "2.1.0")
        newest = null
        val updater = updater()
        updater.look()
        updater.until(UpdateStep.READY)
        assertTrue(files.onlyWifi.isEmpty())
    }

    @Test
    fun theFileOfTheInstalledVersionIsThrownAway() = runBlocking {
        files.states[7] = ApkState(UpdateStep.READY, 1f)
        prefs.setPendingUpdate(7, "2.0.0")
        newest = null
        val updater = updater()
        updater.look()
        assertNull(updater.state.value)
        assertEquals(listOf(7L), files.removed)
        assertEquals("", prefs.pendingUpdateVersion.first())
    }

    @Test
    fun aFailedDownloadCanBeTriedAgain() = runBlocking {
        prefs.setAutoUpdate(false)
        files.first = ApkState(UpdateStep.FAILED, 0f)
        val updater = updater()
        updater.look()
        updater.update()
        updater.until(UpdateStep.FAILED)
        files.first = ApkState(UpdateStep.DOWNLOADING, 0.5f)
        updater.update()
        assertEquals(0.5f, updater.until(UpdateStep.DOWNLOADING)!!.progress, 0f)
    }

    @Test
    fun notesAreReadableInBothLanguages() {
        val body = "Hello.\n\n**Play**\n- New player\n\n## Français\nBonjour.\n- Nouveau lecteur\n**Full Changelog**: https://x"
        assertEquals("Hello.\n\nPlay\n• New player", plainNotes(body, french = false))
        assertEquals("Bonjour.\n• Nouveau lecteur", plainNotes(body, french = true))
        assertEquals("Hi", plainNotes("Hi", french = true))
    }
}
