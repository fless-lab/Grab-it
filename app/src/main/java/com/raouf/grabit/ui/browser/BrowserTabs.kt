package com.raouf.grabit.ui.browser

import kotlinx.coroutines.withContext
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewCompat
import androidx.webkit.ScriptHandler
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.engine.BrowserSessions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** One open page. Without an address it is a new tab, showing the shortcuts. */
class BrowserTab(val id: Long, address: String = "") {
    var url by mutableStateOf(address)
    var title by mutableStateOf("")
    var home by mutableStateOf(address.isEmpty())
    var desktop by mutableStateOf(false)
    /** Between 0 and 1 while the page loads. */
    var progress by mutableStateOf<Float?>(null)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var failed by mutableStateOf(false)
    /** What the page looked like when it was last left, kept in memory only. */
    var picture by mutableStateOf<ImageBitmap?>(null)
    val media = mutableStateListOf<FoundMedia>()
    var web by mutableStateOf<WebView?>(null)
        internal set
    /** Changes when the page needs a new view: the old one was closed to save memory, or killed by the system. */
    var generation by mutableIntStateOf(0)
        internal set
    internal var usedAt = 0L
    internal var pruner: ScriptHandler? = null
    /** How far down the page was, to go back there once it has loaded again. */
    internal var scroll = 0

    fun found(item: FoundMedia?) {
        if (item != null && media.size < MAX_MEDIA && media.none { it.url == item.url }) media += item
    }

    fun go(address: String) {
        url = address
        home = false
        scroll = 0
        failed = false
        web?.loadUrl(address)
    }

    /** The page before, or the shortcuts. */
    fun back() {
        if (web?.canGoBack() == true) web?.goBack() else home = true
    }
}

/** What a page asks of the screen that shows it. */
interface PageHost {
    fun onBar(visible: Boolean)
    fun onFullscreen(view: View, done: WebChromeClient.CustomViewCallback)
    fun onFullscreenEnd()
    fun onLink(url: String)
    fun onMediaFile()
    /** The page offers a file that isn't a video or music. */
    fun onFile(url: String)
}

/**
 * The open tabs. They outlive the browser's screen, so that looking at a preview or at the downloads loses nothing. Unless
 * the person says otherwise, the open pages are kept until they are closed, without the places visited before.
 */
@Singleton
class BrowserTabs @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: BrowserSessions,
    private val prefs: UserPreferences,
    private val dao: DownloadDao,
    private val filters: FilterLists,
    private val store: TabStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var nextId = 1L
    private var clock = 0L
    val tabs = mutableStateListOf<BrowserTab>()
    var current by mutableStateOf(BrowserTab(0))
        private set
    var host: PageHost? = null
    /** Sites where ads are let through. */
    var adsAllowed by mutableStateOf(emptySet<String>())
        private set
    private var keep = true

    init {
        // The system may have ended the app before the last visit was erased
        scope.launch { eraseVisit() }
        scope.launch { prefs.adsAllowed.collect { adsAllowed = it } }
        scope.launch {
            prefs.reopenTabs.collect {
                keep = it
                if (!it) store.clear()
            }
        }
        restore()
    }

    /** The pages left open last time. Each one loads when it is first looked at. */
    private fun restore() {
        val saved = store.read() ?: run { open(); return }
        saved.tabs.forEach { kept ->
            tabs += BrowserTab(nextId++, kept.url).also {
                it.title = kept.title
                it.desktop = kept.desktop
                it.home = kept.home
                it.scroll = kept.scroll
            }
        }
        show(tabs[saved.current])
    }

    /** Writes down the open pages: the app can be ended at any moment once it is left. */
    fun save() {
        if (!keep) return
        val open = tabs.map { SavedTab(it.url, it.title, it.desktop, it.home, it.web?.scrollY ?: it.scroll) }
        store.write(SavedTabs(open, tabs.indexOf(current).coerceAtLeast(0)))
    }

    fun blocksAds(url: String) = siteOf(hostOf(url)) !in adsAllowed

    fun setBlocksAds(tab: BrowserTab, on: Boolean) {
        val site = siteOf(hostOf(tab.url))
        adsAllowed = if (on) adsAllowed - site else adsAllowed + site
        scope.launch { prefs.setAdsAllowed(site, !on) }
        tab.web?.let { pruneAds(tab, it) }
        tab.web?.reload()
    }

    /** YouTube's ads come from the same servers as its videos: they are taken out of what the page reads, before it does. */
    private fun pruneAds(tab: BrowserTab, web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val wanted = "youtube.com" !in adsAllowed
        if (wanted && tab.pruner == null) tab.pruner = WebViewCompat.addDocumentStartJavaScript(web, AdBlocker.YOUTUBE_PRUNE_SCRIPT, setOf("https://*.youtube.com"))
        else if (!wanted) tab.pruner = tab.pruner?.let { it.remove(); null }
    }

    /** Hides what the lists name on this page. */
    private fun hideAds(tab: BrowserTab, web: WebView) {
        val engine = filters.engine ?: return
        if (!blocksAds(tab.url)) return
        val host = hostOf(tab.url)
        scope.launch {
            val style = withContext(Dispatchers.Default) { engine.styleFor(host) }
            // The page may be gone, or another one, by now
            if (style.isNotEmpty() && tab.web === web && hostOf(tab.url) == host) web.evaluateJavascript(AdBlocker.addStyle(style), null)
        }
    }

    fun open(url: String = ""): BrowserTab {
        // A tab still on its shortcuts takes the page rather than staying behind, empty
        val tab = current.takeIf { it in tabs && it.home && it.web == null }?.also { if (url.isNotEmpty()) it.go(url) }
            ?: BrowserTab(nextId++, url).also { tabs.add(tabs.indexOf(current) + 1, it) }
        show(tab)
        return tab
    }

    fun show(tab: BrowserTab) {
        if (current !== tab) snap(current)
        current = tab
        tab.usedAt = ++clock
    }

    fun close(tab: BrowserTab) {
        val at = tabs.indexOf(tab)
        if (at < 0) return
        tabs.removeAt(at)
        release(tab)
        if (tab === current) tabs.getOrNull(at.coerceAtMost(tabs.lastIndex))?.let(::show) ?: run { open() }
        save()
    }

    /** Ends the visit: every page closes, and unless the person stays signed in, sites forget them. */
    fun closeAll() {
        tabs.toList().forEach(::release)
        tabs.clear()
        store.clear()
        open()
        scope.launch { eraseVisit() }
    }

    fun forgetSites() {
        sessions.clear()
        WebStorage.getInstance().deleteAllData()
    }

    private suspend fun eraseVisit() {
        if (prefs.staySignedIn.first()) return
        try {
            sessions.clear(keepFiles = dao.countNeedingAccount() > 0)
            WebStorage.getInstance().deleteAllData()
        } catch (_: RuntimeException) {
            // The system's web component is missing or being updated
        }
    }

    /** Keeps a small picture of the page, for the overview. */
    fun snap(tab: BrowserTab) {
        val web = tab.web ?: return
        if (tab.home || web.width == 0 || web.height == 0) return
        try {
            val scale = SNAP_WIDTH.toFloat() / web.width
            val height = (web.width * SNAP_RATIO).toInt().coerceAtMost(web.height)
            val bitmap = Bitmap.createBitmap(SNAP_WIDTH, (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.RGB_565)
            Canvas(bitmap).run {
                scale(scale, scale)
                translate(-web.scrollX.toFloat(), -web.scrollY.toFloat())
                web.draw(this)
            }
            tab.picture = bitmap.asImageBitmap()
        } catch (_: RuntimeException) {
            // Some pages can't be drawn: the overview shows their name
        }
    }

    private fun release(tab: BrowserTab) {
        val web = tab.web ?: return
        tab.scroll = web.scrollY
        tab.web = null
        tab.pruner = null
        tab.generation++
        (web.parent as? ViewGroup)?.removeView(web)
        web.stopLoading()
        web.clearHistory()
        web.clearCache(true)
        web.destroy()
    }

    /** The tab's page, ready to be shown in [activity]. Pages left alone for long are closed, and load again when needed. */
    fun attach(tab: BrowserTab, activity: Activity, background: Int): WebView {
        filters.prepare()
        val web = tab.web ?: create(tab, activity, background).also { page ->
            tab.web = page
            pruneAds(tab, page)
            page.loadUrl(tab.url)
            tabs.filter { it !== tab && it.web != null }.sortedByDescending { it.usedAt }.drop(MAX_ALIVE - 1).forEach(::release)
        }
        // Menus and dialogs of the page need the screen; when it goes, detach() lets go of it
        (web.context as MutableContextWrapper).baseContext = activity
        (web.parent as? ViewGroup)?.removeView(web)
        web.onResume()
        return web
    }

    fun detach(web: WebView) {
        (web.context as? MutableContextWrapper)?.baseContext = context
        web.onPause()
    }

    fun setDesktop(tab: BrowserTab, on: Boolean) {
        tab.desktop = on
        tab.web?.run {
            settings.userAgentString = agent(WebSettings.getDefaultUserAgent(context), on)
            // A phone's own address stays a phone's page whatever the browser says it is
            if (on) loadUrl(desktopAddress(tab.url)) else reload()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(tab: BrowserTab, activity: Activity, background: Int) = WebView(MutableContextWrapper(activity)).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(background)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = agent(userAgentString, tab.desktop)
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        sessions.rememberAgent(settings.userAgentString)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        // The bar leaves while reading on, and comes back at the first move up
        setOnScrollChangeListener { _, _, y, _, oldY ->
            if (y - oldY > SCROLL_STEP && y > SCROLL_STEP * 4) host?.onBar(false)
            else if (oldY - y > SCROLL_STEP || y == 0) host?.onBar(true)
        }
        setOnLongClickListener {
            val hit = hitTestResult
            when (hit.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    // For a picture inside a link, only this gives the link
                    val answer = Handler(Looper.getMainLooper()) { message ->
                        message.data.getString("url")?.takeIf { it.startsWith("http") }?.let { host?.onLink(it) }
                        true
                    }
                    requestFocusNodeHref(answer.obtainMessage())
                    true
                }
                else -> false
            }
        }
        webViewClient = PageClient(tab)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (tab.progress != null) tab.progress = newProgress / 100f
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                tab.title = title.orEmpty()
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null && callback != null) host?.onFullscreen(view, callback)
            }

            override fun onHideCustomView() {
                host?.onFullscreenEnd()
            }
        }
        setDownloadListener { url, _, _, type, _ ->
            if (type.orEmpty().startsWith("video/") || type.orEmpty().startsWith("audio/")) {
                tab.found(MediaFinder.fromPlayer(url))
                if (tab === current && tab.media.isNotEmpty()) host?.onMediaFile()
            } else if (tab === current && url.startsWith("http")) {
                host?.onFile(url)
            }
        }
    }

    private inner class PageClient(private val tab: BrowserTab) : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val url = request?.url?.toString() ?: return null
            // A page the user opens is never an ad, whatever its address looks like
            if (request.isForMainFrame) return null
            if (blocksAds(tab.url) && isAd(url, tab.url, request.requestHeaders?.get("Accept"))) return AdBlocker.createEmptyResponse()
            MediaFinder.fromRequest(url)?.let { item -> view?.post { tab.found(item) } }
            return null
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            tab.progress = 0f
            tab.failed = false
            moveTo(view, url)
            if (tab === current) host?.onBar(true)
        }

        /** Pages that name no colour of their own count on a white one behind their black text. */
        override fun onPageCommitVisible(view: WebView?, url: String?) {
            view?.setBackgroundColor(Color.WHITE)
            view?.let { hideAds(tab, it) }
            if (tab.desktop) view?.evaluateJavascript(WIDE_PAGE_SCRIPT, null)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            tab.progress = null
            moveTo(view, url)
            if (blocksAds(tab.url)) view?.evaluateJavascript(AdBlocker.CLEAN_SCRIPT, null)
            view?.let { hideAds(tab, it) }
            if (tab.desktop) view?.evaluateJavascript(WIDE_PAGE_SCRIPT, null)
            skipYouTubeAds(view, url)
            val target = tab.scroll
            tab.scroll = 0
            if (view != null && target > 0) scrollBack(tab, view, target, 0, SCROLL_TRIES)
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            moveTo(view, url)
            skipYouTubeAds(view, url)
        }

        /** A page is often still growing when it says it has loaded. */
        private fun scrollBack(tab: BrowserTab, web: WebView, target: Int, reached: Int, tries: Int) {
            // Left, or already being read elsewhere: the reader decides
            if (tab.web !== web || web.scrollY != reached) return
            web.scrollTo(0, target)
            val now = web.scrollY
            if (now < target && tries > 1) web.postDelayed({ scrollBack(tab, web, target, now, tries - 1) }, SCROLL_WAIT)
            else if (tab === current) host?.onBar(true)
        }

        /** The lists, and a short list of its own for the instant they aren't read yet. */
        private fun isAd(url: String, page: String, accept: String?): Boolean {
            val engine = filters.engine ?: return AdBlocker.shouldBlock(url, page)
            return AdBlocker.isAdNetwork(url) || engine.blocks(url, hostOf(page), requestType(url, accept))
        }

        private fun moveTo(view: WebView?, url: String?) {
            if (url != null && url != tab.url) {
                tab.url = url
                tab.media.clear()
            }
            tab.canGoBack = view?.canGoBack() == true
            tab.canGoForward = view?.canGoForward() == true
        }

        private fun skipYouTubeAds(view: WebView?, url: String?) {
            val site = shownHost(url.orEmpty()).lowercase()
            if (blocksAds(url.orEmpty()) && (site.endsWith("youtube.com") || site == "youtu.be")) view?.evaluateJavascript(AdBlocker.getYouTubeAdSkipScript(), null)
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val scheme = request?.url?.scheme?.lowercase() ?: return false
            // Links that open other apps (snssdk, intent, market...) stay out
            if (scheme == "magnet" && tab === current && request.hasGesture()) host?.onFile(request.url.toString())
            if (scheme != "http" && scheme != "https") return true
            // Ad networks never get the page, even when a tap meant for the site was hijacked
            val target = request.url.toString()
            if (!blocksAds(tab.url)) return false
            val page = hostOf(tab.url)
            val elsewhere = siteOf(hostOf(target)) != siteOf(page)
            return AdBlocker.isAdNetwork(target) ||
                elsewhere && filters.engine?.blocks(target, page, FilterEngine.Type.POPUP) == true ||
                !request.hasGesture() && !request.isRedirect && AdBlocker.shouldBlock(target, tab.url)
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            if (request?.isForMainFrame == true) tab.failed = true
        }

        /** Without this, the whole app would close with the page. */
        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            tab.failed = true
            tab.progress = null
            tab.web = null
            tab.generation++
            (view?.parent as? ViewGroup)?.removeView(view)
            view?.destroy()
            return true
        }
    }

    private companion object {
        /** Each live page takes a lot of memory. */
        const val MAX_ALIVE = 4
        const val SNAP_WIDTH = 360
        const val SNAP_RATIO = 1.25f
        const val SCROLL_STEP = 12
        const val SCROLL_TRIES = 12
        const val SCROLL_WAIT = 250L
    }
}

/** Sites treat an app's embedded page as second class: present the same browser without that mark. */
internal fun agent(default: String, desktop: Boolean): String {
    val plain = default.replace("; wv", "")
    return if (!desktop) plain
    else plain.replace(Regex("""\([^)]*\)"""), "(X11; Linux x86_64)").let { it.replace("(X11; Linux x86_64) Chrome", "(KHTML, like Gecko) Chrome") }
        .replace("Version/4.0 ", "").replace(" Mobile", "")
}

/** Sites lay themselves out for the width they are told of: a computer's, to get a computer's page. */
private const val WIDE_PAGE_SCRIPT = """
    (function() {
        var meta = document.querySelector('meta[name=viewport]');
        if (!meta) { meta = document.createElement('meta'); meta.name = 'viewport'; (document.head || document.documentElement).appendChild(meta); }
        if (meta.getAttribute('content') !== 'width=1280') meta.setAttribute('content', 'width=1280');
    })();
"""

/** The same page on the site's address for computers. */
internal fun desktopAddress(url: String): String {
    val wide = url.replaceFirst(Regex("""^(https?://)(m|mobile)\."""), "$1www.")
    // YouTube sends a phone back to its phone site unless asked like this
    if (!wide.startsWith("https://www.youtube.com") || "app=desktop" in wide) return wide
    val page = wide.substringBefore('#')
    return page + (if ('?' in page) "&" else "?") + "app=desktop" + wide.removePrefix(page)
}
