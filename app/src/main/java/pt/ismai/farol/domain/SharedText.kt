package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.TargetType

/**
 * Finds the domains or the IP in text shared from another app ("Look at this https://x.com/a, it is great").
 * The result goes through [TargetNormalizer], so only a valid host is ever returned.
 */
object SharedText {
    private val WHITESPACE = Regex("\\s+")
    /** Found anywhere, because a link can be glued to the text before it ("See:https://a.com"). */
    private val LINK = Regex("https?://[^\\s<>\"\u201c\u201d\u00ab\u00bb]+", RegexOption.IGNORE_CASE)
    private val EDGE_PUNCTUATION = charArrayOf(
        '(', ')', '[', ']', '<', '>', '"', '\'', ',', ';', ':', '.', '!', '?',
        '\u201c', '\u201d', '\u2018', '\u2019', '\u00ab', '\u00bb', '\u2026',
    )
    /** "em:" in "Pague em:site.com", which would otherwise be read as the host and a port. */
    private val LABEL_PREFIX = Regex("^\\p{L}+:(?=\\p{L})")
    /** The next sentence glued to a link without a path: "https://ctt.pt.Obrigado". */
    private val GLUED_SENTENCE = Regex("^(https?://[^/?#]+)\\.(\\p{Lu}\\p{Ll}+)$")

    /**
     * Without "https://", a word with a dot is only taken for a domain if its ending exists: every
     * two-letter country code, and the common longer ones.
     */
    private val ENDINGS = setOf(
        "com", "net", "org", "gov", "edu", "int", "mil", "info", "biz", "name", "pro", "mobi", "asia", "tel",
        "cat", "jobs", "travel", "museum", "coop", "aero", "post", "app", "dev", "xyz", "top", "online",
        "site", "shop", "store", "blog", "club", "vip", "icu", "live", "link", "click", "space", "website",
        "fun", "tech", "cloud", "page", "web", "bank", "pay", "support", "help", "today", "world", "life",
        "work", "news", "email", "digital", "services", "agency", "group", "money", "finance", "cash",
        "zip", "mov", "win", "bid", "loan", "men", "date", "review", "stream", "download", "monster",
        "quest", "sbs", "cfd", "rest", "bond", "lol", "wiki", "art", "ink", "one", "run", "company",
        "center", "network", "solutions", "systems", "example", "test",
    )

    /** A message with more addresses than this is not something to choose from. */
    private const val MAX_TARGETS = 20

    private class Found(val targets: List<String>, val ignored: Int)

    /** The first of [extractTargets], or null if there is none. */
    fun extractTarget(text: String?): String? = extractTargets(text).firstOrNull()

    /**
     * The different hosts in [text]: first those of the links, then the words that look like a domain
     * (a scam may hide behind a real link), or an IP when it is the whole text.
     */
    fun extractTargets(text: String?): List<String> = find(text).targets

    /**
     * The link of [text] that leads to [target], so it can be opened after the analysis. Null if there
     * is none or if there are several: Farol cannot tell which one the user meant.
     */
    fun linkTo(text: String?, target: String): String? =
        links(text.orEmpty()).filter { TargetNormalizer.parse(it)?.value == target }.singleOrNull()

    /** How many links of [text] are not in [extractTargets]: unreadable ones and those past the limit. */
    fun ignoredLinks(text: String?): Int = find(text).ignored

    private fun find(text: String?): Found {
        if (text.isNullOrBlank()) return Found(emptyList(), 0)
        val links = links(text)
        val parsed = links.map { it to TargetNormalizer.parse(it)?.value }
        val linked = parsed.mapNotNull { it.second }
        val unreadable = parsed.count { it.second == null }
        // The user meant the link: with only invalid ones, another name in the text is not an answer.
        if (links.isNotEmpty() && linked.isEmpty()) return Found(emptyList(), unreadable)
        val all = (linked + hostsWithoutLink(LINK.replace(text, " "))).distinct()
        val kept = all.take(MAX_TARGETS)
        return Found(kept, unreadable + linked.distinct().count { it !in kept })
    }

    private fun links(text: String): List<String> =
        LINK.findAll(text).map { unglued(it.value.trimEnd(*EDGE_PUNCTUATION)) }.distinct().toList()

    private fun unglued(link: String): String {
        val glued = GLUED_SENTENCE.matchEntire(link) ?: return link
        return if (knownEnding(glued.groupValues[2].lowercase())) link else glued.groupValues[1]
    }

    private fun knownEnding(ending: String): Boolean =
        ending.length == 2 || ending in ENDINGS || ending.startsWith("xn--")

    private fun hostsWithoutLink(text: String): List<String> {
        val words = text.trim().split(WHITESPACE).map { it.trim(*EDGE_PUNCTUATION) }.filter { it.isNotEmpty() }
        return words
            .filter { '@' !in it } // an e-mail address is not a target
            .mapNotNull { TargetNormalizer.parse(it.replace(LABEL_PREFIX, "")) }
            // Inside a sentence, four numbers with dots may be a price or a version.
            .filter { it.type == TargetType.DOMAIN || words.size == 1 }
            // A single word was shared on purpose; inside a sentence "fatura.pdf" is not a site.
            .filter { it.type == TargetType.IP || words.size == 1 || knownEnding(it.value.substringAfterLast('.')) }
            .map { it.value }
    }
}
