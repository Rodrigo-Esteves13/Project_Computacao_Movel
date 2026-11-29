package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.TargetType

/**
 * Finds the domain or IP in text shared from another app ("Look at this https://x.com/a, it is great").
 * The result goes through [TargetNormalizer], so only a valid host is ever returned.
 */
object SharedText {
    private val WHITESPACE = Regex("\\s+")
    /** Found anywhere, because a link can be glued to the text before it ("See:https://a.com"). */
    private val LINK = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
    private val EDGE_PUNCTUATION = charArrayOf('(', ')', '[', ']', '<', '>', '"', '\'', ',', ';', '.', '!', '?')

    /**
     * The host of the first valid link in [text]. In a text without links, the first word that looks
     * like a domain, or an IP when it is the whole text. null if none.
     */
    fun extractTarget(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val links = LINK.findAll(text).map { it.value.trimEnd(*EDGE_PUNCTUATION) }.toList()
        if (links.isNotEmpty()) return links.firstNotNullOfOrNull { TargetNormalizer.parse(it)?.value }
        return hostWithoutLink(text)
    }

    private fun hostWithoutLink(text: String): String? {
        val words = text.trim().split(WHITESPACE).map { it.trim(*EDGE_PUNCTUATION) }.filter { it.isNotEmpty() }
        return words
            .filter { '@' !in it } // an e-mail address is not a target
            .mapNotNull { TargetNormalizer.parse(it) }
            // Inside a sentence, four numbers with dots may be a price or a version.
            .firstOrNull { it.type == TargetType.DOMAIN || words.size == 1 }
            ?.value
    }
}
