package com.raouf.grabit.ui.browser

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** The ad blocking lists: those shipped with the app, replaced by fresh ones from their authors every few days. */
@Singleton
class FilterLists @Inject constructor(@ApplicationContext private val context: Context) {
    /** Null for the first instants, while the lists are read. */
    @Volatile
    var engine: FilterEngine? = null
        private set
    private var asked = false

    /** Called when the browser is first used: nothing is read for someone who never browses. */
    fun prepare() {
        if (asked) return
        asked = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                read()
                if (renew()) read()
            } catch (e: Exception) {
                Log.w(TAG, "Filter lists: ${e.message}")
            }
        }
    }

    private fun fresh(name: String) = File(File(context.filesDir, "filters"), name)

    private fun read() {
        engine = FilterEngine.parse(
            LISTS.keys.asSequence().flatMap { name ->
                val newer = fresh(name)
                // An app update may bring lists more recent than the last ones fetched
                val own = newer.exists() && newer.lastModified() > installedAt()
                (if (own) newer.readLines() else context.assets.open("filters/$name").bufferedReader().readLines()).asSequence()
            },
        )
    }

    private fun installedAt() = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime

    private fun renew(): Boolean = LISTS.count { (name, address) ->
        val file = fresh(name)
        val last = maxOf(file.lastModified(), installedAt())
        if (System.currentTimeMillis() - last < EVERY_MS) return@count false
        try {
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            val text = try {
                connection.inputStream.bufferedReader().readText()
            } finally {
                connection.disconnect()
            }
            // A sign-in page of a hotel network is not a list
            if (!text.startsWith("[Adblock") || text.length < 100_000) return@count false
            file.parentFile?.mkdirs()
            val next = File(file.path + ".part")
            next.writeText(text)
            next.renameTo(file)
        } catch (e: Exception) {
            Log.w(TAG, "$name not renewed: ${e.message}")
            false
        }
    } > 0

    private companion object {
        const val TAG = "FilterLists"
        const val EVERY_MS = 4 * 24 * 3_600_000L
        val LISTS = mapOf(
            "easylist.txt" to "https://easylist.to/easylist/easylist.txt",
            "easyprivacy.txt" to "https://easylist.to/easylist/easyprivacy.txt",
            "liste_fr.txt" to "https://easylist-downloads.adblockplus.org/liste_fr.txt",
        )
    }
}
