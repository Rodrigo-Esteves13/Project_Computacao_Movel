package pt.ismai.farol

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import pt.ismai.farol.domain.Texts

/**
 * [Texts] for plain JVM tests: reads the real res/values/strings*.xml, so the English assertions
 * of the tests prove the resource texts.
 */
object TestTexts : Texts {
    private val documents: List<Element> by lazy {
        val files = File("src/main/res/values").listFiles { file -> file.name.startsWith("strings") }
        files.orEmpty().map { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it).documentElement }
    }

    private val strings: Map<String, String> by lazy {
        documents.flatMap { it.children("string") }.associate { it.getAttribute("name") to unescape(it.textContent) }
    }

    /** Plural name -> quantity ("one", "other") -> text. */
    private val plurals: Map<String, Map<String, String>> by lazy {
        documents.flatMap { it.children("plurals") }.associate { plural ->
            plural.getAttribute("name") to
                plural.children("item").associate { it.getAttribute("quantity") to unescape(it.textContent) }
        }
    }

    /** Resource id -> name, read from the generated R classes. */
    private val stringNames by lazy { names(R.string::class.java) }
    private val pluralNames by lazy { names(R.plurals::class.java) }

    override fun get(id: Int, vararg args: Any): String = format(strings.getValue(stringNames.getValue(id)), args)

    /** English plural rules: "one" for 1, "other" for everything else. */
    override fun plural(id: Int, count: Int, vararg args: Any): String {
        val forms = plurals.getValue(pluralNames.getValue(id))
        return format(forms.getValue(if (count == 1) "one" else "other"), args)
    }

    private fun format(text: String, args: Array<out Any>): String =
        if (args.isEmpty()) text else String.format(text, *args)

    private fun names(type: Class<*>): Map<Int, String> = type.fields.associate { it.getInt(null) to it.name }

    private fun Element.children(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    /** The backslash escapes of Android string resources. The texts use no quoting or repeated spaces. */
    private fun unescape(text: String): String = Regex("""\\(u[0-9a-fA-F]{4}|.)""").replace(text) {
        val escape = it.groupValues[1]
        when {
            escape.length > 1 -> escape.drop(1).toInt(16).toChar().toString()
            escape == "n" -> "\n"
            escape == "t" -> "\t"
            else -> escape
        }
    }
}
