package com.raouf.grabit.engine.torrent

private val v1 = Regex("xt=urn:btih:([0-9a-f]{40})", RegexOption.IGNORE_CASE)
private val v2 = Regex("xt=urn:btmh:1220([0-9a-f]{64})", RegexOption.IGNORE_CASE)

fun isMagnet(link: String): Boolean = link.startsWith("magnet:?", ignoreCase = true) && "urn:bt" in link.lowercase()

/** Something that can only be a torrent, to look at before anything else. */
fun isTorrentLink(link: String): Boolean = isMagnet(link) || link.startsWith("content://") ||
    link.startsWith("http", ignoreCase = true) && link.substringBefore('?').substringBefore('#').endsWith(".torrent", ignoreCase = true)

/** What tells one torrent from another, in a link made by [TorrentEngine.keep]. */
internal fun torrentKey(link: String): String? =
    (v1.find(link) ?: v2.find(link))?.groupValues?.get(1)?.take(40)?.lowercase()
