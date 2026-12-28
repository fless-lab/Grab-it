package com.raouf.grabit.ui.browser

import android.content.Context
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** An open page as it is kept: where it is and how far down. Never where it has been. */
data class SavedTab(val url: String, val title: String = "", val desktop: Boolean = false, val home: Boolean = false, val scroll: Int = 0)

data class SavedTabs(val tabs: List<SavedTab>, val current: Int)

internal fun tabsOf(json: String): SavedTabs? = try {
    // Gson leaves what a damaged file lacks empty, whatever the types say
    val saved: SavedTabs? = Gson().fromJson(json, SavedTabs::class.java)
    val pages = saved?.tabs.orEmpty().filter { (it.url as String?)?.startsWith("http") == true }
    val current = saved?.tabs.orEmpty().getOrNull(saved?.current ?: 0)
    if (pages.isEmpty()) null
    else SavedTabs(pages.map { it.copy(title = (it.title as String?).orEmpty()) }, pages.indexOf(current).coerceAtLeast(0))
} catch (_: RuntimeException) {
    null
}

/** The open pages, on the phone only and out of its backups, so that the browser comes back as it was left. */
@Singleton
class TabStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.noBackupFilesDir, "tabs.json")

    fun read(): SavedTabs? = try {
        if (file.exists()) tabsOf(file.readText()) else null
    } catch (_: IOException) {
        null
    }

    fun write(tabs: SavedTabs) {
        if (tabs.tabs.none { it.url.startsWith("http") }) return clear()
        try {
            // Written aside first: the app can be ended at any moment
            val next = File(file.path + ".new")
            next.writeText(Gson().toJson(tabs))
            next.renameTo(file)
        } catch (_: IOException) {
            // A full phone: the pages are simply not remembered
        }
    }

    fun clear() {
        file.delete()
    }
}
