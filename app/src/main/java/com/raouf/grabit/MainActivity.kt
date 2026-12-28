package com.raouf.grabit

import com.raouf.grabit.engine.torrent.isMagnet
import com.raouf.grabit.engine.torrent.isTorrentLink
import com.raouf.grabit.domain.model.linkIn
import com.raouf.grabit.ui.theme.ThemeMode
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.domain.model.isPlaylistUrl
import com.raouf.grabit.engine.host.DownloadScheduler
import com.raouf.grabit.engine.host.EngineNotifications
import com.raouf.grabit.data.security.BiometricHelper
import com.raouf.grabit.data.updater.AppUpdater
import com.raouf.grabit.ui.lock.AppLock
import com.raouf.grabit.ui.lock.LockScreen
import com.raouf.grabit.ui.navigation.GrabitNavGraph
import com.raouf.grabit.ui.navigation.Routes
import com.raouf.grabit.ui.theme.GrabitTheme
import com.raouf.grabit.ui.update.UpdateOffer
import android.widget.Toast
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var appLock: AppLock
    @Inject lateinit var prefs: UserPreferences
    @Inject lateinit var updater: AppUpdater
    @Inject lateinit var repository: DownloadRepository
    @Inject lateinit var scheduler: DownloadScheduler
    @Inject lateinit var notifications: EngineNotifications

    private var sharedUrl by mutableStateOf<String?>(null)
    /** Shared to "Grab'it Audio". */
    private var sharedSound = false
    private var clipboardUrl by mutableStateOf<String?>(null)
    private var themeMode by mutableStateOf(ThemeMode.PHONE)
    private var onboardingDone by mutableStateOf(true)
    private var lockEnabled by mutableStateOf(false)
    private var lastClipboardText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ShareShortcuts.publish(this)

        // Read initial state synchronously to avoid UI flash
        runBlocking {
            onboardingDone = prefs.onboardingDone.first()
            themeMode = prefs.themeMode.first()
            lockEnabled = prefs.appLock.first()
        }
        lifecycleScope.launch { prefs.appLock.collect { lockEnabled = it } }

        // Keep collecting theme changes
        lifecycleScope.launch {
            prefs.themeMode.collect { themeMode = it }
        }

        // Development builds are not the published app: never offer to replace them
        if (!BuildConfig.DEBUG) lifecycleScope.launch { updater.look() }

        // A rotation recreates the activity with the same intent: handle it only once
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            GrabitTheme(darkTheme = if (themeMode == ThemeMode.PHONE) isSystemInDarkTheme() else themeMode == ThemeMode.DARK) {
                // Keeps the current screen while the lock covers it
                val screens = rememberSaveableStateHolder()
                if (isLocked()) {
                    LockScreen(onUnlock = ::askToUnlock)
                    return@GrabitTheme
                }

                screens.SaveableStateProvider("app") {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val navController = rememberNavController()
                        val startDest = if (onboardingDone) Routes.HOME else Routes.ONBOARDING

                        // On the main screens only, never over what a shared link opened
                        val banner: @Composable () -> Unit = { if (onboardingDone) UpdateOffer(updater) }
                        GrabitNavGraph(
                            banner = banner,
                            navController = navController,
                            sharedUrl = sharedUrl,
                            sharedSound = sharedSound,
                            onSharedUrlConsumed = { sharedUrl = null },
                            clipboardUrl = clipboardUrl,
                            onDismissClipboard = { clipboardUrl = null },
                            startDestination = startDest,
                            onOnboardingComplete = { folderUri ->
                                lifecycleScope.launch {
                                    if (folderUri != null) {
                                        prefs.setDownloadDir(folderUri)
                                    }
                                    prefs.setOnboardingDone()
                                    onboardingDone = true
                                askForStorage()
                                }
                            },
                        )

                    }
                }
            }
        }
    }

    private val storagePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var askedForStorage = false

    /** Up to Android 9, saving to the shared Download folder needs a permission. */
    private fun askForStorage() {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P || askedForStorage || !onboardingDone) return
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) return
        askedForStorage = true
        lifecycleScope.launch { if (prefs.downloadDirUri.first() == null) storagePermission.launch(permission) }
    }

    /** A phone without any screen lock has nothing to ask for. */
    private fun isLocked() = lockEnabled && !appLock.unlocked && BiometricHelper.isAvailable(this)

    private fun askToUnlock() = BiometricHelper.authenticate(
        activity = this,
        title = str(R.string.unlock_grabit),
        subtitle = str(R.string.verify_to_access_your_downloads),
        onSuccess = appLock::unlock,
    )

    override fun onStart() {
        super.onStart()
        // Without a lock the app counts as unlocked: turning it on in the settings must not throw the user out
        if (!lockEnabled) appLock.unlock()
        askForStorage()
        if (isLocked()) askToUnlock()
        notifications.onAppOpened()
        lifecycleScope.launch { scheduler.kick() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) checkClipboard()
    }

    private fun handleIntent(intent: Intent?) {
        val url: String? = when (intent?.action) {
            // ACTION_SEND is routed through ShareReceiverActivity (handles quick mode there)
            // but arrives here when quick mode is OFF (forwarded by ShareReceiverActivity)
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (text != null) {
                        if (text.startsWith("content://")) text else linkIn(text) ?: text
                    } else null
                } else null
            }
            // Deep links (ACTION_VIEW) come directly to MainActivity
            Intent.ACTION_VIEW -> {
                val deepUrl = intent.data?.toString()
                if (!deepUrl.isNullOrBlank()) {
                    lifecycleScope.launch {
                        if (prefs.quickMode.first() && !isPlaylistUrl(deepUrl) && !isTorrentLink(deepUrl)) {
                            repository.enqueueLink(deepUrl)
                            Toast.makeText(this@MainActivity, str(R.string.added_to_your_downloads), Toast.LENGTH_SHORT).show()
                        } else {
                            sharedSound = false
                            sharedUrl = deepUrl
                        }
                    }
                }
                null
            }
            else -> null
        }

        if (url.isNullOrBlank()) return
        sharedSound = intent?.getBooleanExtra(ShareReceiverActivity.EXTRA_SOUND, false) == true
        sharedUrl = url
    }

    private fun checkClipboard() {
        lifecycleScope.launch {
            val enabled = prefs.clipboardMonitor.first()
            if (!enabled) return@launch

            val cm = getSystemService(ClipboardManager::class.java)
            val clip = cm.primaryClip ?: return@launch
            if (clip.itemCount == 0) return@launch

            val text = clip.getItemAt(0).text?.toString() ?: return@launch
            if (text == lastClipboardText) return@launch

            val url = linkIn(text) ?: return@launch

            val videoHosts = listOf("youtube.com", "youtu.be", "facebook.com", "fb.watch",
                "instagram.com", "tiktok.com", "twitter.com", "x.com", "linkedin.com")
            if (!isMagnet(url) && videoHosts.none { it in url.lowercase() }) return@launch

            lastClipboardText = text
            clipboardUrl = url
        }
    }
}
