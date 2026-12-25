package com.raouf.grabit

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Every text exists in every language, and none is left in the code. */
class WordsTest {

    private fun words(folder: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        fun all(tag: String) = root.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
        return all("string").filter { it.getAttribute("translatable") != "false" }.associate { it.getAttribute("name") to it.textContent } +
            all("item").associate { "${(it.parentNode as Element).getAttribute("name")}/${it.getAttribute("quantity")}" to it.textContent }
    }

    private val value = Regex("%\\d\\$[sd]")

    @Test
    fun bothLanguagesSayTheSameThings() {
        val english = words("values")
        val french = words("values-fr")
        assertEquals(english.keys, french.keys)
        english.filterKeys { '/' !in it }.forEach { (name, text) ->
            assertEquals(name, value.findAll(text).map { it.value }.sorted().toList(), value.findAll(french.getValue(name)).map { it.value }.sorted().toList())
        }
    }

    @Test
    fun noTextIsLeftInTheScreens() {
        val written = Regex("""(Text\(|Icon\([^"]*, |[lL]abel = (?="[A-Z])|contentDescription = |Title\(|makeText\([^"]*)"(?!Grab'it)[^"$]*[A-Za-z]{2}""")
        val left = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().filter { written.containsMatchIn(it) && !it.trim().startsWith("//") }.map { "${file.name}: ${it.trim()}" }
        }.toList()
        assertEquals(emptyList<String>(), left)
    }
}
