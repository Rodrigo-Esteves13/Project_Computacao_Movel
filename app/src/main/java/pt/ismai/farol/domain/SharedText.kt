package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.TargetType

/**
 * Finds the domains or the IP in text shared from another app ("Look at this https://x.com/a, it is great").
 * The result goes through [TargetNormalizer], so only a valid host is ever returned.
 */
object SharedText {
    private val WHITESPACE = Regex("\\s+")
    /** Found anywhere, because a link can be glued to the text before it ("See:https://a.com"). */
    private val LINK = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
    private val EDGE_PUNCTUATION = charArrayOf('(', ')', '[', ']', '<', '>', '"', '\'', ',', ';', '.', '!', '?')

    /** A message with more addresses than this is not something to choose from. */
    private const val MAX_TARGETS = 20

    /** The first of [extractTargets], or null if there is none. */
    fun extractTarget(text: String?): String? = extractTargets(text).firstOrNull()

    /**
     * The different hosts in [text]: first those of the links, then the words that look like a domain
     * (a scam may hide behind a real link), or an IP when it is the whole text.
     */
    fun extractTargets(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val links = LINK.findAll(text).map { it.value.trimEnd(*EDGE_PUNCTUATION) }.toList()
        val linked = links.mapNotNull { TargetNormalizer.parse(it)?.value }
        // The user meant the link: with only invalid ones, another name in the text is not an answer.
        if (links.isNotEmpty() && linked.isEmpty()) return emptyList()
        return (linked + hostsWithoutLink(LINK.replace(text, " "))).distinct().take(MAX_TARGETS)
    }

    private fun hostsWithoutLink(text: String): List<String> {
        val words = text.trim().split(WHITESPACE).map { it.trim(*EDGE_PUNCTUATION) }.filter { it.isNotEmpty() }
        return words
            .filter { '@' !in it } // an e-mail address is not a target
            .mapNotNull { TargetNormalizer.parse(it) }
            // Inside a sentence, four numbers with dots may be a price or a version.
            .filter { it.type == TargetType.DOMAIN || words.size == 1 }
            .map { it.value }
    }
}
