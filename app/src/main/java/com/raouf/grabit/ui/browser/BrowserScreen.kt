package com.raouf.grabit.ui.browser

import com.raouf.grabit.str
import com.raouf.grabit.R
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.net.URLEncoder

@Composable
fun BrowserScreen(
    onBack: () -> Unit,
    onDownloadUrl: (String) -> Unit,
    onDownloadMedia: (url: String, page: String, title: String) -> Unit,
    /** The shortcuts are in front: there is room for the app's own bar. */
    onHome: (Boolean) -> Unit,
    /** To the list of downloads; the pages stay open. */
    onDownloads: () -> Unit,
    initialUrl: String? = null,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val activity = context as Activity
    val tabs = viewModel.tabs
    val tab = tabs.current
    val favorites = viewModel.favorites.collectAsStateWithLifecycle().value
    var opened by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var overview by remember { mutableStateOf(false) }
    var barVisible by remember { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf<View?>(null) }
    var fullscreenDone by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var showMedia by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf<String?>(null) }
    val videoDetected = remember(tab.url) { isVideoPage(tab.url) }
    val background = MaterialTheme.colorScheme.background.toArgb()

    fun exitFullscreen() {
        fullscreen = null
        fullscreenDone?.onCustomViewHidden()
        fullscreenDone = null
    }
    fun navigateTo(text: String) {
        editing = false
        barVisible = true
        tab.go(addressFor(text))
    }
    fun share(address: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address)
        context.startActivity(Intent.createChooser(send, null))
    }
    fun showOverview() {
        tabs.snap(tab)
        overview = true
    }

    LaunchedEffect(Unit) {
        if (!opened && initialUrl != null) tabs.open(initialUrl)
        opened = true
    }
    LaunchedEffect(tab.home, overview) { onHome(tab.home && !overview) }
    LaunchedEffect(tab, tab.url, tab.home) {
        showMedia = false
        while (!tab.home) {
            delay(1_500)
            tab.web?.evaluateJavascript(MediaFinder.SCRIPT) { json -> parseList(json).forEach { tab.found(MediaFinder.fromPlayer(it)) } }
        }
    }
    DisposableEffect(Unit) {
        val host = object : PageHost {
            override fun onBar(visible: Boolean) { barVisible = visible }
            override fun onFullscreen(view: View, done: WebChromeClient.CustomViewCallback) {
                fullscreen = view
                fullscreenDone = done
            }
            override fun onFullscreenEnd() {
                fullscreen = null
                fullscreenDone = null
            }
            override fun onLink(url: String) { link = url }
            override fun onMediaFile() { showMedia = true }
            override fun onFile(url: String) = onDownloadMedia(url, tab.url, "")
        }
        tabs.host = host
        onDispose {
            if (tabs.host === host) tabs.host = null
            CookieManager.getInstance().flush()
        }
    }
    // Leaving the screen or the app: what is open is written down, in case the app is ended meanwhile
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) tabs.save() }
        owner.lifecycle.addObserver(watch)
        onDispose {
            owner.lifecycle.removeObserver(watch)
            tabs.save()
        }
    }
    BackHandler(enabled = !tab.home) { tab.back() }

    val grabbable = !tab.home && (videoDetected || tab.media.isNotEmpty())
    fun grab() { if (tab.media.isEmpty()) onDownloadUrl(tab.url) else showMedia = true }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (tab.home) QuickLinksPage(
            tabCount = tabs.tabs.size, onTabs = ::showOverview, onSearch = { editing = true }, onOpen = ::navigateTo,
            favorites = favorites, onRemoveFavorite = { viewModel.toggleFavorite(it.url, it.name) },
            left = tab.url.takeIf { it.isNotEmpty() }?.let(::shownHost), onReturn = { tab.home = false },
            staySignedIn = viewModel.staySignedIn.collectAsStateWithLifecycle().value,
            onStaySignedIn = viewModel::setStaySignedIn, onClearData = tabs::forgetSites,
        )
        else Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f)) {
                // A page whose process was killed waits for "Retry"
                if (tab.web != null || !tab.failed) key(tab.id, tab.generation) {
                    AndroidView(
                        factory = { tabs.attach(tab, activity, background) }, modifier = Modifier.fillMaxSize(),
                        onRelease = { tabs.detach(it as WebView) },
                    )
                }
                if (tab.failed) PageFailed(onRetry = {
                    tab.failed = false
                    tab.web?.reload()
                })
                if (grabbable && !barVisible) Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp)) {
                    GrabButton(tab.media.size, ::grab)
                }
            }
            AnimatedVisibility(barVisible, enter = expandVertically(), exit = shrinkVertically()) {
                BrowserBar(
                    tab = tab, tabCount = tabs.tabs.size, found = tab.media.size.takeIf { grabbable },
                    onTabs = ::showOverview, onNewTab = { tabs.open() }, onEdit = { editing = true }, onGrab = ::grab,
                    onDesktop = { tabs.setDesktop(tab, !tab.desktop) }, onShare = { share(tab.url) },
                    onClose = { tabs.closeAll(); onBack() },
                    favorite = favorites.any { it.url == tab.url }, onFavorite = { viewModel.toggleFavorite(tab.url, tab.title) },
                    onDownloads = onDownloads,
                    blocksAds = tabs.blocksAds(tab.url), onBlocksAds = { tabs.setBlocksAds(tab, !tabs.blocksAds(tab.url)) },
                )
            }
        }
        AnimatedVisibility(overview, enter = fadeIn(), exit = fadeOut()) {
            TabsOverview(
                tabs = tabs.tabs, current = tab,
                onShow = { tabs.show(it); overview = false }, onClose = tabs::close, onNew = { tabs.open(); overview = false },
                onCloseAll = { tabs.closeAll(); overview = false }, onDismiss = { overview = false },
            )
        }
        if (editing) AddressEditor(if (tab.home) "" else tab.url, onGo = ::navigateTo, onDismiss = { editing = false })
        fullscreen?.let { video ->
            BackHandler { exitFullscreen() }
            AndroidView(factory = { video }, modifier = Modifier.fillMaxSize().background(Color.Black))
        }
    }

    if (showMedia && tab.media.isNotEmpty()) MediaSheet(
        tab.media, onDismiss = { showMedia = false },
        onPage = { showMedia = false; onDownloadUrl(tab.url) },
        onMedia = { showMedia = false; onDownloadMedia(it.url, tab.url, tab.title) },
    )
    link?.let { address ->
        LinkSheet(
            address, onDismiss = { link = null },
            onNewTab = { link = null; tabs.open(address) },
            onDownload = { link = null; onDownloadUrl(address) },
            onCopy = {
                link = null
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(str(R.string.link), address))
            },
            onShare = { link = null; share(address) },
        )
    }
}

/** Words are searched; anything that looks like an address is opened. "3.5" and "e.g." are words. */
internal fun addressFor(text: String): String {
    val typed = text.trim()
    val host = typed.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
    return when {
        typed.startsWith("http://", ignoreCase = true) || typed.startsWith("https://", ignoreCase = true) -> typed
        typed.any { it.isWhitespace() } -> searchFor(typed)
        // Devices of the home network rarely offer a secure connection.
        Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host) || host.equals("localhost", ignoreCase = true) -> "http://$typed"
        Regex("""[\p{L}\p{N}_-]+(\.[\p{L}\p{N}_-]+)*\.(\p{L}{2,}|xn--[\w-]+)""").matches(host) -> "https://$typed"
        else -> searchFor(typed)
    }
}

private fun searchFor(words: String) = "https://www.google.com/search?q=${URLEncoder.encode(words, "UTF-8")}"
