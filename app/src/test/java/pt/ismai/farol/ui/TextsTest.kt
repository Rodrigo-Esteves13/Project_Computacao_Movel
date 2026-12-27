package pt.ismai.farol.ui

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import java.io.File
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.R
import pt.ismai.farol.TestTexts
import pt.ismai.farol.util.AndroidTexts

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TextsTest {
    private val texts by lazy { AndroidTexts(ApplicationProvider.getApplicationContext<Application>()) }

    /** The plain JVM reader used by the other tests must give what Android gives. */
    @Test
    fun testTextsReadTheResourcesAsAndroidDoes() {
        // R also lists the strings of the libraries, which TestTexts does not have: only ours are compared.
        val own = R.string::class.java.fields.filter { runCatching { TestTexts.get(it.getInt(null)) }.isSuccess }
        assertTrue(own.size > 150)
        own.forEach { assertEquals(it.name, texts.get(it.getInt(null)), TestTexts.get(it.getInt(null))) }

        // Two arguments, for the texts that use both: the formatter ignores the spare one.
        val ownPlurals = R.plurals::class.java.fields
            .filter { runCatching { TestTexts.plural(it.getInt(null), 1, 1, 1) }.isSuccess }
        assertEquals(12, ownPlurals.size)
        for (field in ownPlurals) {
            val id = field.getInt(null)
            for (n in 0..3) assertEquals(field.name, texts.plural(id, n, n, n), TestTexts.plural(id, n, n, n))
        }
    }

    /** French uses the singular for 0: the English texts must not. */
    @Config(qualifiers = "fr-rFR")
    @Test
    fun pluralsFollowEnglishRulesOnAnyDevice() {
        assertEquals("0 days", texts.plural(R.plurals.duration_days, 0, 0))
        assertEquals("1 day", texts.plural(R.plurals.duration_days, 1, 1))
    }

    @Config(qualifiers = "pt-rPT")
    @Test
    fun portuguesePhonesGetPortugueseTextsAndPlurals() {
        assertEquals("Favoritos", texts.get(R.string.favorites_title))
        assertEquals("0 dias", texts.plural(R.plurals.duration_days, 0, 0))
        assertEquals("1 dia", texts.plural(R.plurals.duration_days, 1, 1))
        assertEquals("2 dias", texts.plural(R.plurals.duration_days, 2, 2))
    }

    /** A missing translation, or one with other arguments, would show English or crash. */
    @Test
    fun everyTextIsTranslated_withTheSameArguments() {
        fun texts(folder: String): Map<String, List<String>> =
            File("src/main/res/$folder").listFiles { f -> f.name.startsWith("strings") }.orEmpty().flatMap { file ->
                val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
                listOf("string", "item").flatMap { tag ->
                    val nodes = root.getElementsByTagName(tag)
                    (0 until nodes.length).map { nodes.item(it) as Element }.map { node ->
                        val name = node.getAttribute("name").ifEmpty {
                            (node.parentNode as Element).getAttribute("name") + "/" + node.getAttribute("quantity")
                        }
                        name to Regex("%\\d\\$[sd]|%%").findAll(node.textContent).map { it.value }.sorted().toList()
                    }
                }
            }.toMap()
        val english = texts("values")
        assertTrue(english.size > 400)
        assertEquals(english, texts("values-pt"))
    }
}
