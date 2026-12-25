package com.raouf.grabit

import android.annotation.SuppressLint
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The app's texts, from anywhere: screens, notifications, errors. They follow the phone's language, or the one chosen in
 * the settings. A change of language opens the screens again.
 */
@SuppressLint("StaticFieldLeak") // The application's own context
object Words {

    /** In the settings; the first one is the phone's. */
    val languages = listOf("", "en", "fr")

    private lateinit var app: Context
    private var context: Context? = null

    fun start(application: Context) {
        app = application
        context = chosenBefore13().takeIf { it.isNotEmpty() }?.let { app.speaking(it) }
    }

    internal val resources get() = (context ?: app).resources

    /** For numbers. */
    val locale: Locale get() = resources.configuration.locales[0]

    /** "" follows the phone. */
    var language: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.getSystemService(LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language.orEmpty()
        } else chosenBefore13()
        private set(value) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(value)
            } else {
                app.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, value).apply()
                context = value.takeIf { it.isNotEmpty() }?.let { app.speaking(it) }
            }
        }

    fun speak(activity: Activity, language: String) {
        if (language == this.language) return
        this.language = language
        // Android does it by itself from version 13 on
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) activity.recreate()
    }

    private fun chosenBefore13(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "" else app.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()

    private fun Context.speaking(language: String): Context =
        createConfigurationContext(Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) })

    private const val FILE = "language"
    private const val KEY = "chosen"
}

fun str(@StringRes id: Int, vararg values: Any): String =
    if (values.isEmpty()) Words.resources.getString(id) else Words.resources.getString(id, *values)

/** The first value in the text is [count]. */
fun plural(@PluralsRes id: Int, count: Int, vararg others: Any): String = Words.resources.getQuantityString(id, count, count, *others)

/** 0.5 is "50%". */
fun percentOf(share: Float): String = str(R.string.percent, (share * 100).roundToInt())
