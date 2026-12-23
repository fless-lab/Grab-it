package com.raouf.grabit.engine

/** Some sites answer without an account at another address for the same video. */
object SiteLinks {

    private val vimeoPage = Regex("""^https?://(?:www\.)?vimeo\.com/(\d+)(?:/([0-9a-f]+))?/?(?:[?#].*)?$""", RegexOption.IGNORE_CASE)

    fun withoutAccount(url: String): String = vimeoPage.find(url)?.let { match ->
        val (id, key) = match.destructured
        "https://player.vimeo.com/video/$id" + if (key.isEmpty()) "" else "?h=$key"
    } ?: url
}
