package com.raouf.grabit.ui

import com.raouf.grabit.ui.browser.FilterEngine
import com.raouf.grabit.ui.browser.FilterEngine.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FilterEngineTest {
    private fun engine(vararg rules: String) = FilterEngine.parse(rules.asSequence())

    @Test
    fun aDomainRuleCoversItsSubdomainsAndNothingElse() {
        val engine = engine("||ads.example^")
        assertTrue(engine.blocks("https://cdn.ads.example/a.js", "site.com", Type.SCRIPT))
        assertFalse(engine.blocks("https://badads.example/a.js", "site.com", Type.SCRIPT))
    }

    @Test
    fun patternsSeparatorsAndOptionsAreHonoured() {
        val engine = engine("/banners/*/big^", "||track.io/pixel\$image,third-party", "-ad-unit.\$domain=news.com|~sport.news.com")
        assertTrue(engine.blocks("https://a.com/banners/x/big?1", "a.com", Type.IMAGE))
        assertFalse(engine.blocks("https://a.com/banners/x/bigger", "a.com", Type.IMAGE))
        assertTrue(engine.blocks("https://track.io/pixel.gif", "a.com", Type.IMAGE))
        assertFalse(engine.blocks("https://track.io/pixel.gif", "track.io", Type.IMAGE))
        assertFalse(engine.blocks("https://track.io/pixel.js", "a.com", Type.SCRIPT))
        assertTrue(engine.blocks("https://x.com/a-ad-unit.js", "news.com", Type.SCRIPT))
        assertFalse(engine.blocks("https://x.com/a-ad-unit.js", "sport.news.com", Type.SCRIPT))
        assertFalse(engine.blocks("https://x.com/a-ad-unit.js", "other.com", Type.SCRIPT))
    }

    @Test
    fun exceptionsWin() {
        val engine = engine("||ads.example^", "@@||ads.example/needed.js\$script", "@@||trusted.com^\$document")
        assertFalse(engine.blocks("https://ads.example/needed.js", "a.com", Type.SCRIPT))
        assertTrue(engine.blocks("https://ads.example/other.js", "a.com", Type.SCRIPT))
        assertFalse(engine.blocks("https://ads.example/other.js", "trusted.com", Type.SCRIPT))
    }

    @Test
    fun rulesThatCannotBeHonouredBlockNothing() {
        val engine = engine("||a.com^\$csp=script-src", "||b.com^\$removeparam=x", "/reg(ex)/", "\$script")
        listOf("https://a.com/x", "https://b.com/x", "https://c.com/reg").forEach { assertFalse(it, engine.blocks(it, "d.com", Type.SCRIPT)) }
    }

    @Test
    fun hidingFollowsTheSiteAndItsExceptions() {
        val engine = engine("##.ad", "news.com##.promo", "shop.com#@#.ad", "a.com##div:has-text(Ad)", "@@||quiet.com^\$elemhide")
        assertEquals(".ad{display:none!important}\n.promo{display:none!important}\n", engine.styleFor("www.news.com"))
        assertEquals("", engine.styleFor("shop.com"))
        assertEquals("", engine.styleFor("quiet.com"))
        assertEquals(".ad{display:none!important}\n", engine.styleFor("a.com"))
    }

    /** The lists as shipped: they must block what they are for, and leave the ordinary web alone. */
    @Test
    fun theShippedListsDoTheirJob() {
        val lists = File("src/main/assets/filters").listFiles { f -> f.name != "NOTICE.txt" }!!
        val engine = FilterEngine.parse(lists.asSequence().flatMap { it.readLines().asSequence() })
        listOf(
            "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js" to Type.SCRIPT,
            "https://securepubads.g.doubleclick.net/tag/js/gpt.js" to Type.SCRIPT,
            "https://www.google-analytics.com/analytics.js" to Type.SCRIPT,
            "https://cdn.taboola.com/libtrc/x/loader.js" to Type.SCRIPT,
            "https://static.criteo.net/js/ld/ld.js" to Type.SCRIPT,
        ).forEach { (url, type) -> assertTrue(url, engine.blocks(url, "lemonde.fr", type)) }
        listOf(
            "https://www.youtube.com/s/desktop/main.js" to "youtube.com",
            "https://i.ytimg.com/vi/x/hqdefault.jpg" to "youtube.com",
            "https://rr1---sn-x.googlevideo.com/videoplayback?itag=18" to "youtube.com",
            "https://static.xx.fbcdn.net/rsrc.php/v3/app.js" to "facebook.com",
            "https://fr.wikipedia.org/w/load.php?modules=startup" to "fr.wikipedia.org",
            "https://t.co/abc" to "x.com",
            "https://github.githubassets.com/assets/app.js" to "github.com",
        ).forEach { (url, page) -> assertFalse(url, engine.blocks(url, page, Type.ANY_REQUEST)) }
        assertTrue(engine.styleFor("lemonde.fr").length > 100_000)

        val start = System.nanoTime()
        repeat(2_000) { engine.blocks("https://cdn.example.org/assets/js/app.min.js?v=$it", "example.org", Type.SCRIPT) }
        assertTrue("too slow", (System.nanoTime() - start) / 2_000 < 2_000_000)
    }
}
