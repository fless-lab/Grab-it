package com.raouf.grabit.ui.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    onBack: () -> Unit,
    onDownloadUrl: (String) -> Unit,
    onDownloadMedia: (url: String, page: String, title: String) -> Unit,
    initialUrl: String? = null,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var currentUrl by rememberSaveable { mutableStateOf(initialUrl ?: "") }
    var showHomePage by rememberSaveable { mutableStateOf(initialUrl == null) }
    var desktop by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var barVisible by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var failed by remember { mutableStateOf(false) }
    // A new number replaces the web view, whose process can be killed by the system
    var generation by remember { mutableIntStateOf(0) }
    var fullscreen by remember { mutableStateOf<View?>(null) }
    var fullscreenDone by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    val media = remember { mutableStateListOf<FoundMedia>() }
    var showMedia by remember { mutableStateOf(false) }
    val videoDetected = remember(currentUrl) { isVideoPage(currentUrl) }
    val bgColor = MaterialTheme.colorScheme.background.toArgb()

    fun exitFullscreen() {
        fullscreen = null
        fullscreenDone?.onCustomViewHidden()
        fullscreenDone = null
    }
    fun found(item: FoundMedia?) {
        if (item != null && media.size < MAX_MEDIA && media.none { it.url == item.url }) media += item
    }
    fun navigateTo(text: String) {
        val url = when {
            text.startsWith("http://") || text.startsWith("https://") -> text
            text.contains(".") && !text.contains(" ") -> "https://$text"
            else -> "https://www.google.com/search?q=${java.net.URLEncoder.encode(text, "UTF-8")}"
        }
        editing = false
        currentUrl = url
        showHomePage = false
        webView?.loadUrl(url)
    }
    fun grab() {
        if (media.isEmpty()) onDownloadUrl(currentUrl) else showMedia = true
    }

    LaunchedEffect(currentUrl, showHomePage) {
        media.clear()
        showMedia = false
        while (!showHomePage) {
            delay(1_500)
            webView?.evaluateJavascript(MediaFinder.SCRIPT) { json -> parseList(json).forEach { found(MediaFinder.fromPlayer(it)) } }
        }
    }
    BackHandler(enabled = !showHomePage) {
        if (webView?.canGoBack() == true) webView?.goBack() else showHomePage = true
    }
    DisposableEffect(Unit) { onDispose { CookieManager.getInstance().flush() } }

    val grabbable = !showHomePage && (videoDetected || media.isNotEmpty())
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (showHomePage) {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                QuickLinksPage(
                    onClose = onBack,
                    onSearch = { editing = true },
                    onQuickLinkClick = { url -> navigateTo(url) },
                    staySignedIn = viewModel.staySignedIn.collectAsStateWithLifecycle().value,
                    onStaySignedIn = viewModel::setStaySignedIn,
                    onClearData = viewModel::clearData,
                )
            }
        } else {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.weight(1f)) {
                    key(generation) {
                        AndroidView(
                            factory = { context ->
                                WebView(context).apply {
                                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                    setBackgroundColor(bgColor)
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        useWideViewPort = true
                                        loadWithOverviewMode = true
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                        setSupportMultipleWindows(false)
                                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                        userAgentString = agent(settings.userAgentString, desktop)
                                        mediaPlaybackRequiresUserGesture = false
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                    }
                                    viewModel.rememberAgent(settings.userAgentString)
                                    val wv = this
                                    CookieManager.getInstance().apply {
                                        setAcceptCookie(true)
                                        setAcceptThirdPartyCookies(wv, true)
                                    }
                                    // The bar leaves while reading on, and comes back at the first move up
                                    setOnScrollChangeListener { _, _, y, _, oldY ->
                                        if (y - oldY > SCROLL_STEP && y > SCROLL_STEP * 4) barVisible = false
                                        else if (oldY - y > SCROLL_STEP || y == 0) barVisible = true
                                    }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString() ?: return null
                                    // A page the user opens is never an ad, whatever its address looks like
                                    if (request.isForMainFrame) return null
                                    if (AdBlocker.shouldBlock(reqUrl, currentUrl)) {
                                        return AdBlocker.createEmptyResponse()
                                    }
                                    MediaFinder.fromRequest(reqUrl)?.let { item -> view?.post { found(item) } }
                                    return null
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: Bitmap?,
                                ) {
                                    isLoading = true
                                    barVisible = true
                                    failed = false
                                    url?.let {
                                        currentUrl = it
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isLoading = false
                                    canGoBack = view?.canGoBack() ?: false
                                    canGoForward = view?.canGoForward() ?: false
                                    url?.let {
                                        currentUrl = it
                                    }
                                    view?.evaluateJavascript(AdBlocker.CLEAN_SCRIPT, null)
                                    // YouTube ad skip (only on YouTube)
                                    val u = url?.lowercase() ?: ""
                                    if ("youtube.com" in u || "youtu.be" in u) {
                                        view?.evaluateJavascript(
                                            AdBlocker.getYouTubeAdSkipScript(), null,
                                        )
                                    }
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean,
                                ) {
                                    super.doUpdateVisitedHistory(view, url, isReload)
                                    url?.let {
                                        currentUrl = it
                                        canGoBack = view?.canGoBack() ?: false
                                        canGoForward = view?.canGoForward() ?: false
                                    }
                                    val u = url?.lowercase() ?: ""
                                    if ("youtube.com" in u) {
                                        view?.evaluateJavascript(
                                            AdBlocker.getYouTubeAdSkipScript(), null,
                                        )
                                    }
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase() ?: return false
                                    // Links that open other apps (snssdk, intent, market...) stay out
                                    if (scheme != "http" && scheme != "https") return true
                                    // Ad networks never get the page, even when a tap meant for the site was hijacked
                                    val target = request.url.toString()
                                    return AdBlocker.isAdNetwork(target) ||
                                        !request.hasGesture() && !request.isRedirect && AdBlocker.shouldBlock(target, currentUrl)
                                }

                                override fun onReceivedError(
                                    view: WebView?, request: WebResourceRequest?, error: WebResourceError?,
                                ) {
                                    if (request?.isForMainFrame == true) failed = true
                                }

                                /** Without this, the whole app would close with the page. */
                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                    failed = true
                                    webView = null
                                    generation++
                                    return true
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(
                                    view: WebView?,
                                    newProgress: Int,
                                ) {
                                    loadProgress = newProgress / 100f
                                }

                                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                    fullscreen = view
                                    fullscreenDone = callback
                                }

                                override fun onHideCustomView() {
                                    fullscreen = null
                                    fullscreenDone = null
                                }
                            }

                            setDownloadListener { url, _, _, type, _ ->
                                        if (type.orEmpty().startsWith("video/") || type.orEmpty().startsWith("audio/")) {
                                            found(MediaFinder.fromPlayer(url))
                                            showMedia = media.isNotEmpty()
                                        }
                                    }
                                    webView = this
                                    if (currentUrl.isNotBlank()) loadUrl(currentUrl)
                                }
                            },
                            onRelease = { view ->
                                if (webView === view) webView = null
                                view.stopLoading()
                                view.clearHistory()
                                view.clearCache(true)
                                view.destroy()
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (failed) PageFailed(onRetry = { failed = false; webView?.reload() ?: generation++ })
                    if (grabbable && !barVisible) Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp)) {
                        GrabButton(media.size, ::grab)
                    }
                }
                AnimatedVisibility(barVisible, enter = expandVertically(), exit = shrinkVertically()) {
                    BrowserBar(
                        url = currentUrl, progress = loadProgress.takeIf { isLoading }, canGoBack = canGoBack, canGoForward = canGoForward,
                        desktop = desktop, found = media.size.takeIf { grabbable },
                        onBack = { if (webView?.canGoBack() == true) webView?.goBack() else showHomePage = true },
                        onForward = { webView?.goForward() },
                        onReload = { if (isLoading) webView?.stopLoading() else webView?.reload() },
                        onHome = { showHomePage = true },
                        onEdit = { editing = true },
                        onGrab = ::grab,
                        onDesktop = {
                            desktop = !desktop
                            webView?.run {
                                settings.userAgentString = agent(WebSettings.getDefaultUserAgent(context), desktop)
                                reload()
                            }
                        },
                        onShare = {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, currentUrl)
                            context.startActivity(Intent.createChooser(send, null))
                        },
                        onClose = onBack,
                    )
                }
            }
        }
        if (editing) AddressEditor(if (showHomePage) "" else currentUrl, onGo = ::navigateTo, onDismiss = { editing = false })
        fullscreen?.let { video ->
            BackHandler { exitFullscreen() }
            AndroidView(factory = { video }, modifier = Modifier.fillMaxSize().background(Color.Black))
        }
    }

    if (showMedia && media.isNotEmpty()) {
        MediaSheet(
            media, onDismiss = { showMedia = false },
            onPage = { showMedia = false; onDownloadUrl(currentUrl) },
            onMedia = { showMedia = false; onDownloadMedia(it.url, currentUrl, webView?.title.orEmpty()) },
        )
    }
}

private const val SCROLL_STEP = 12

/** Sites treat an app's embedded page as second class: present the same browser without that mark. */
private fun agent(default: String, desktop: Boolean): String {
    val plain = default.replace("; wv", "")
    return if (!desktop) plain
    else plain.replace(Regex("""\([^)]*\)"""), "(X11; Linux x86_64)").let { it.replace("(X11; Linux x86_64) Chrome", "(KHTML, like Gecko) Chrome") }
        .replace("Version/4.0 ", "").replace(" Mobile", "")
}
