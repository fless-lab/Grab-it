package com.raouf.grabit.ui.browser

import com.google.gson.Gson

/** A page the user keeps at hand. */
data class Favorite(val name: String, val url: String) {
    /** Asked from the site itself: nobody else learns what the user keeps. */
    val iconUrl get() = url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/').substringBefore('?') + "/favicon.ico"
}

/** Adds the page, or takes it away when it is already kept. */
internal fun toggled(favorites: List<Favorite>, url: String, title: String): List<Favorite> =
    if (favorites.any { it.url == url }) favorites.filterNot { it.url == url }
    else favorites + Favorite(title.trim().ifEmpty { shownHost(url) }, url)

internal fun favoritesOf(stored: String?): List<Favorite> = try {
    Gson().fromJson(stored.orEmpty(), Array<Favorite>::class.java)?.toList().orEmpty()
} catch (_: RuntimeException) {
    emptyList()
}
