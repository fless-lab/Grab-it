package com.raouf.grabit.ui.browser

/**
 * Applies filter lists written for ad blockers (EasyList and alike): which requests to refuse, and which parts of a page
 * to hide. Rules it can't honour exactly are left out, so that nothing is blocked by a half-understood one.
 */
class FilterEngine private constructor(
    private val blocking: RuleIndex,
    private val allowing: RuleIndex,
    private val hidden: List<String>,
    private val hiddenOn: Map<String, List<String>>,
    private val shownOn: Map<String, Set<String>>,
) {
    /** What a request is for; several when the browser doesn't tell. */
    object Type {
        const val SCRIPT = 1
        const val IMAGE = 2
        const val STYLESHEET = 4
        const val XHR = 8
        const val FRAME = 16
        const val MEDIA = 32
        const val FONT = 64
        const val OTHER = 128
        const val POPUP = 256
        /** Only for exceptions that concern a whole page. */
        const val DOCUMENT = 512
        const val NO_HIDING = 1024
        const val NO_GENERIC_HIDING = 2048
        const val ANY_REQUEST = SCRIPT or IMAGE or STYLESHEET or XHR or FRAME or MEDIA or FONT or OTHER
    }

    fun blocks(url: String, pageHost: String, type: Int): Boolean {
        val request = Request(url, pageHost, type)
        val rule = blocking.find(request) ?: return false
        if (rule.important) return true
        return allowing.find(request) == null && !pageAllowed(pageHost, Type.DOCUMENT)
    }

    private fun pageAllowed(host: String, what: Int) = allowing.find(Request("https://$host/", host, what)) != null

    /** A style that hides what the lists name for this page. */
    fun styleFor(host: String): String {
        if (host.isEmpty() || pageAllowed(host, Type.DOCUMENT) || pageAllowed(host, Type.NO_HIDING)) return ""
        val names = parentsOf(host)
        val shown = names.flatMapTo(HashSet()) { shownOn[it].orEmpty() }
        val generic = if (pageAllowed(host, Type.NO_GENERIC_HIDING)) emptyList() else hidden
        val own = names.flatMap { hiddenOn[it].orEmpty() }
        // One rule each: a selector this browser doesn't know then only spoils itself
        return buildString {
            (generic.asSequence() + own.asSequence()).filter { it !in shown }.forEach { append(it).append("{display:none!important}\n") }
        }
    }

    private class Request(val url: String, val pageHost: String, val type: Int) {
        val lower = url.lowercase()
        val host = hostOf(lower)
        val thirdParty = pageHost.isNotEmpty() && siteOf(host) != siteOf(pageHost)
    }

    private class Rule(
        val pattern: String,
        val types: Int,
        /** 1: only for other sites, -1: only for the site itself. */
        val party: Int,
        val onDomains: List<String>?,
        val notOnDomains: List<String>?,
        val important: Boolean,
        val hostOnly: Boolean,
    ) {
        private val regex by lazy { Regex(toRegex(pattern)) }

        fun applies(request: Request): Boolean {
            if (types and request.type == 0) return false
            if (party == 1 && !request.thirdParty || party == -1 && request.thirdParty) return false
            if (onDomains != null || notOnDomains != null) {
                val names = parentsOf(request.pageHost)
                if (notOnDomains != null && names.any { it in notOnDomains }) return false
                if (onDomains != null && names.none { it in onDomains }) return false
            }
            return hostOnly || regex.containsMatchIn(request.lower)
        }
    }

    private class RuleIndex {
        /** "||example.com^": found by the request's host alone. */
        val byHost = HashMap<String, MutableList<Rule>>()
        /** Other rules, under a word every address they match must contain. */
        val byWord = HashMap<String, MutableList<Rule>>()
        val others = ArrayList<Rule>()

        fun add(rule: Rule) {
            if (rule.hostOnly) byHost.getOrPut(rule.pattern.drop(2).dropLast(1)) { ArrayList(1) }.add(rule)
            else {
                val word = wordsOf(rule.pattern).minByOrNull { byWord[it]?.size ?: 0 }
                if (word == null) others.add(rule) else byWord.getOrPut(word) { ArrayList(1) }.add(rule)
            }
        }

        fun find(request: Request): Rule? {
            var found: Rule? = null
            fun look(rules: List<Rule>?) {
                rules?.forEach { if ((found == null || it.important && found?.important == false) && it.applies(request)) found = it }
            }
            parentsOf(request.host).forEach { look(byHost[it]) }
            WORD.findAll(request.lower).forEach { look(byWord[it.value]) }
            look(others)
            return found
        }
    }

    companion object {
        private val WORD = Regex("[a-z0-9%]{3,}")
        /** Found in nearly every address: useless to sort rules by. */
        private val COMMON = setOf("http", "https", "www", "com")
        private val HOST_ONLY = Regex("""\|\|[a-z0-9.-]+\^""")
        private val TYPES = mapOf(
            "script" to Type.SCRIPT, "image" to Type.IMAGE, "stylesheet" to Type.STYLESHEET, "css" to Type.STYLESHEET,
            "xmlhttprequest" to Type.XHR, "xhr" to Type.XHR, "subdocument" to Type.FRAME, "frame" to Type.FRAME,
            "media" to Type.MEDIA, "font" to Type.FONT, "other" to Type.OTHER, "ping" to Type.OTHER,
            "websocket" to Type.OTHER, "object" to Type.OTHER, "popup" to Type.POPUP, "document" to Type.DOCUMENT,
            "doc" to Type.DOCUMENT, "elemhide" to Type.NO_HIDING, "ehide" to Type.NO_HIDING,
            "generichide" to Type.NO_GENERIC_HIDING, "ghide" to Type.NO_GENERIC_HIDING,
        )
        /** Selectors that only other blockers understand. */
        private val FOREIGN = listOf(":has-text(", ":-abp-", ":matches-css", ":xpath(", ":upward(", ":contains(", ":remove(", ":style(", "+js(")

        fun parse(lines: Sequence<String>): FilterEngine {
            val blocking = RuleIndex()
            val allowing = RuleIndex()
            val hidden = LinkedHashSet<String>()
            val hiddenOn = HashMap<String, MutableList<String>>()
            val shownOn = HashMap<String, MutableSet<String>>()
            lines.forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line[0] == '!' || line[0] == '[') return@forEach
                val mark = line.indexOf('#')
                if (mark >= 0 && (line.startsWith("##", mark) || line.startsWith("#@#", mark) || line.startsWith("#?#", mark) || line.startsWith("#$#", mark))) {
                    val shows = line.startsWith("#@#", mark)
                    if (!shows && !line.startsWith("##", mark)) return@forEach
                    val selector = line.substring(mark + if (shows) 3 else 2)
                    // A brace would end the style rule and start another
                    if (selector.isEmpty() || '{' in selector || '}' in selector || FOREIGN.any { it in selector }) return@forEach
                    val domains = line.substring(0, mark).split(',').filter { it.isNotEmpty() && !it.startsWith('~') && '*' !in it }
                    when {
                        shows -> domains.forEach { shownOn.getOrPut(it) { HashSet() }.add(selector) }
                        mark == 0 -> hidden.add(selector)
                        else -> domains.forEach { hiddenOn.getOrPut(it) { ArrayList() }.add(selector) }
                    }
                    return@forEach
                }
                val exception = line.startsWith("@@")
                rule(if (exception) line.drop(2) else line, exception)?.let { (if (exception) allowing else blocking).add(it) }
            }
            return FilterEngine(blocking, allowing, hidden.toList(), hiddenOn, shownOn)
        }

        private fun rule(text: String, exception: Boolean): Rule? {
            // A rule written as a regular expression
            if (text.length > 1 && text.startsWith('/') && text.endsWith('/')) return null
            val dollar = text.lastIndexOf('$')
            var pattern = (if (dollar >= 0) text.substring(0, dollar) else text).lowercase()
            var types = 0
            var excluded = 0
            var party = 0
            var on: List<String>? = null
            var notOn: List<String>? = null
            var important = false
            if (dollar >= 0) for (option in text.substring(dollar + 1).split(',')) {
                val name = option.removePrefix("~")
                val negated = name != option
                when {
                    name in TYPES -> if (negated) excluded = excluded or TYPES.getValue(name) else types = types or TYPES.getValue(name)
                    name == "third-party" || name == "3p" -> party = if (negated) -1 else 1
                    name == "first-party" || name == "1p" -> party = if (negated) 1 else -1
                    name.startsWith("domain=") -> {
                        val domains = name.removePrefix("domain=").split('|')
                        if (domains.any { '*' in it }) return null
                        on = domains.filterNot { it.startsWith('~') }.takeIf { it.isNotEmpty() }
                        notOn = domains.filter { it.startsWith('~') }.map { it.drop(1) }.takeIf { it.isNotEmpty() }
                    }
                    name == "important" -> important = true
                    else -> return null
                }
            }
            if (types == 0) types = Type.ANY_REQUEST and excluded.inv()
            if (pattern.startsWith('*')) pattern = pattern.trimStart('*')
            if (pattern.endsWith('*')) pattern = pattern.trimEnd('*')
            // Without an address or a site to limit it, a rule would hit everything
            if (pattern.length < 3 && on == null && !(exception && types and Type.ANY_REQUEST == 0)) return null
            return Rule(pattern, types, party, on, notOn, important, HOST_ONLY.matches(pattern))
        }

        /** Words that must appear whole in an address for the pattern to match it. */
        private fun wordsOf(pattern: String): List<String> = WORD.findAll(pattern).filter {
            val before = pattern.getOrNull(it.range.first - 1)
            val after = pattern.getOrNull(it.range.last + 1)
            before != null && before != '*' && after != null && after != '*' && it.value !in COMMON
        }.map { it.value }.toList()

        private fun toRegex(pattern: String): String {
            var rest = pattern
            val out = StringBuilder()
            if (rest.startsWith("||")) {
                out.append("""^[a-z][a-z0-9+.-]*://([^/?#]*\.)?""")
                rest = rest.drop(2)
            } else if (rest.startsWith('|')) {
                out.append('^')
                rest = rest.drop(1)
            }
            val end = rest.endsWith('|')
            if (end) rest = rest.dropLast(1)
            rest.forEach { c ->
                when (c) {
                    '*' -> out.append(".*")
                    '^' -> out.append("""(?:[^a-z0-9_.%-]|$)""")
                    in 'a'..'z', in '0'..'9' -> out.append(c)
                    else -> out.append('\\').append(c)
                }
            }
            if (end) out.append('$')
            return out.toString()
        }
    }
}

internal fun hostOf(url: String): String =
    url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':')

/** "a.b.example.com", "b.example.com", "example.com", "com". */
internal fun parentsOf(host: String): List<String> =
    if (host.isEmpty()) emptyList() else generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }.toList()

/** The part of a host that one owner registers: "example.com", "example.co.uk". */
internal fun siteOf(host: String): String {
    val labels = host.split('.')
    val wide = labels.size > 2 && labels.last().length == 2 && labels[labels.size - 2] in setOf("co", "com", "net", "org", "gov", "ac", "edu")
    return labels.takeLast(if (wide) 3 else 2).joinToString(".")
}

/** The browser doesn't say what a request is for: the address and what it accepts tell. */
internal fun requestType(url: String, accept: String?): Int {
    val extension = url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()
    val wanted = accept.orEmpty()
    return when {
        extension == "js" || extension == "mjs" -> FilterEngine.Type.SCRIPT
        extension == "css" || "text/css" in wanted -> FilterEngine.Type.STYLESHEET
        extension in setOf("png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico") || wanted.startsWith("image/") -> FilterEngine.Type.IMAGE
        extension in setOf("woff", "woff2", "ttf", "otf") -> FilterEngine.Type.FONT
        extension in setOf("mp4", "webm", "m3u8", "mpd", "ts", "m4s", "mp3", "m4a") -> FilterEngine.Type.MEDIA
        "text/html" in wanted -> FilterEngine.Type.FRAME
        else -> FilterEngine.Type.SCRIPT or FilterEngine.Type.XHR or FilterEngine.Type.OTHER
    }
}
