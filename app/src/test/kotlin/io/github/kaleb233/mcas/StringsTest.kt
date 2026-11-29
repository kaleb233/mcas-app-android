package io.github.kaleb233.mcas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.regex.Pattern
import javax.xml.parsers.DocumentBuilderFactory

/**
 * All texts of the app in both languages (same keys, same placeholders) and the wording rules of ADR 0008/0015:
 * nothing that sounds like a finding or a cause. Synthetic samples and the catalogue are checked as well, because
 * they appear in the screenshots.
 */
class StringsTest {
    private val root = File(".").absoluteFile

    private fun texts(dir: String): Map<String, String> {
        val file = File(root, "src/main/res/$dir/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val result = linkedMapOf<String, String>()
        val strings = document.getElementsByTagName("string")
        for (i in 0 until strings.length) {
            val element = strings.item(i) as Element
            result[element.getAttribute("name")] = element.textContent
        }
        val plurals = document.getElementsByTagName("plurals")
        for (i in 0 until plurals.length) {
            val element = plurals.item(i) as Element
            val items = element.getElementsByTagName("item")
            for (j in 0 until items.length) {
                val item = items.item(j) as Element
                result["${element.getAttribute("name")}#${item.getAttribute("quantity")}"] = item.textContent
            }
        }
        return result
    }

    private val english = texts("values")
    private val german = texts("values-de")

    @Test
    fun everyTextExistsInBothLanguages() {
        assertEquals("keys only in English", emptySet<String>(), english.keys - german.keys)
        assertEquals("keys only in German", emptySet<String>(), german.keys - english.keys)
    }

    @Test
    fun placeholdersMatch() {
        val placeholder = Regex("""%(\d+\$)?[sdf]""")
        for ((key, text) in english) {
            val germanText = german[key] ?: continue
            assertEquals(key, placeholder.findAll(text).map { it.value }.toSet(), placeholder.findAll(germanText).map { it.value }.toSet())
        }
    }

    @Test
    fun wordingNeverSoundsLikeAFindingOrACause() {
        val offending = mutableListOf<String>()
        german.forEach { (key, text) -> if (GERMAN.matcher(text).find()) offending += "de $key: $text" }
        english.forEach { (key, text) -> if (ENGLISH.matcher(text).find()) offending += "en $key: $text" }
        for (source in kotlinSources()) {
            for (literal in LITERAL.findAll(source.readText())) {
                val text = literal.groupValues[1]
                if (GERMAN.matcher(text).find() || ENGLISH.matcher(text).find()) offending += "${source.name}: $text"
            }
        }
        assertTrue(offending.joinToString("\n"), offending.isEmpty())
    }

    private fun kotlinSources(): List<File> =
        listOf(File(root, "src/main/kotlin"), File(root, "../designsystem/src/main/kotlin"))
            .flatMap { dir -> dir.walkTopDown().filter { it.extension == "kt" }.toList() }
            .also { assertTrue("no Kotlin sources found", it.isNotEmpty()) }

    companion object {
        private val GERMAN = Pattern.compile("""\b(positiv|negativ|normal|unauffällig|durch)\b""", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CHARACTER_CLASS)
        private val ENGLISH = Pattern.compile(
            """\b(positive|negative|normal|unremarkable|caused by|due to|because of)\b""",
            Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CHARACTER_CLASS,
        )
        private val LITERAL = Regex(""""((?:[^"\\\n]|\\.)*)"""")
    }
}
