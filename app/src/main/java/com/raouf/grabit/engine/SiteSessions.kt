package com.raouf.grabit.engine

import android.content.Context
import android.webkit.CookieManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

/** How to ask a site as the person signed in to it in the browser. */
data class SiteSession(val cookiesPath: String, val userAgent: String?)

fun interface SiteSessions { fun open(url: String): SiteSession? }

/**
 * Sessions come from the built-in browser, where people sign in themselves. They stay in the app's private storage, are
 * only ever sent to the site they belong to, and only when it refuses to answer without an account.
 */
@Singleton
class BrowserSessions @Inject constructor(@ApplicationContext private val context: Context) : SiteSessions {

    private val dir get() = File(context.filesDir, "sessions")
    private val agentFile get() = File(dir, "agent")

    override fun open(url: String): SiteSession? = try {
        val page = accountPage(url)
        val site = siteOf(page)
        val cookies = CookieManager.getInstance().getCookie(page)?.takeIf { site != YOUTUBE || isSignedInToYouTube(it) }
        val text = site?.let { cookieFile(it, cookies, System.currentTimeMillis()) }
        if (site == null || text == null) null else {
            dir.mkdirs()
            val file = File(dir, "$site.txt").apply { writeText(text) }
            SiteSession(file.path, agentFile.takeIf { it.isFile }?.readText())
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null // The system's web component is missing or being updated
    }

    fun rememberAgent(userAgent: String) {
        try {
            dir.mkdirs()
            agentFile.writeText(userAgent)
        } catch (_: IOException) {
        }
    }

    /** [keepFiles] while unfinished downloads still need the account they were started with. */
    fun clear(keepFiles: Boolean = false) {
        if (!keepFiles) dir.deleteRecursively()
        CookieManager.getInstance().run { removeAllCookies(null); flush() }
    }

    companion object {
        private val prefixes = listOf("www.", "m.", "mobile.", "old.", "web.")
        private const val KEEP_SECONDS = 30 * 24 * 3600L

        private const val YOUTUBE = "youtube.com"

        /** Short links belong to a site whose sign-in is kept under its main name. */
        fun accountPage(url: String): String = if (siteOf(url) == "youtu.be") "https://www.youtube.com/" else url

        /** YouTube gives cookies to every visitor: only a real account answers its question. */
        fun isSignedInToYouTube(cookies: String): Boolean =
            cookies.split(';').any { it.trim().substringBefore('=') in setOf("SAPISID", "__Secure-3PAPISID") }

        /** "reddit.com" for "https://www.reddit.com/…". Never shortened further: "co.uk" is not a site. */
        fun siteOf(url: String): String? {
            val host = try { URI(url.substringBefore('?').substringBefore('#')).host } catch (_: Exception) { null }
            val name = host?.lowercase() ?: return null
            return prefixes.firstOrNull { name.startsWith(it) && name.removePrefix(it).contains('.') }
                ?.let { name.removePrefix(it) } ?: name
        }

        /** The cookie format yt-dlp reads; null when there is nothing to send. */
        fun cookieFile(site: String, header: String?, now: Long): String? {
            val cookies = header.orEmpty().split(';').map { it.trim() }
                .filter { it.indexOf('=') > 0 && it.none { c -> c == '\t' || c == '\n' || c == '\r' } }
            if (cookies.isEmpty()) return null
            val expires = now / 1000 + KEEP_SECONDS
            return cookies.joinToString("\n", "# Netscape HTTP Cookie File\n", "\n") {
                ".$site\tTRUE\t/\tTRUE\t$expires\t${it.substringBefore('=')}\t${it.substringAfter('=')}"
            }
        }
    }
}
