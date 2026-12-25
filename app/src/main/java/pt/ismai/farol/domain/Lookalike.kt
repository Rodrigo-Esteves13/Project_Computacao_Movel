package pt.ismai.farol.domain

import java.net.IDN
import java.text.Normalizer
import pt.ismai.farol.R

/** Why a domain may be imitating something else. */
enum class LookalikeKind { MIXED_ALPHABETS, OTHER_ALPHABET, SIMILAR_TO_BRAND }

/**
 * [shown] is what the user would see in a browser (the Unicode form for international names);
 * [brand] is the well-known name that is being imitated, for [LookalikeKind.SIMILAR_TO_BRAND].
 */
data class LookalikeWarning(val kind: LookalikeKind, val shown: String, val brand: String? = null)

/**
 * Warns about domains made to look like another one. It works offline and is a hint, not a verdict:
 * it knows only a short list of famous names, and an exact match is only flagged under an ending
 * that brands do not use, because the real owner can use many.
 */
object Lookalike {
    private const val PUNYCODE_PREFIX = "xn--"
    /** Shorter brands are one letter away from ordinary words ("baixa" and "caixa", "apply" and "apple"). */
    private const val MIN_BRAND_FOR_TYPO = 6

    private val BRANDS = setOf(
        "google", "paypal", "facebook", "amazon", "microsoft", "apple", "netflix", "instagram",
        "whatsapp", "linkedin", "twitter", "youtube", "outlook", "github", "dropbox", "spotify",
        "binance", "coinbase", "revolut", "santander", "millenniumbcp", "novobanco", "mbway", "caixa",
        "ctt", "dhl", "fedex", "multibanco", "bpi", "montepio", "activobank", "financas", "portaldasfinancas",
        "segurancasocial", "viaverde", "edp", "meo", "nos", "vodafone", "worten", "continente", "olx",
    )

    /** Real names that are one letter away from a brand. */
    private val REAL_NAMES = setOf("revolt", "paypay", "finance", "amazone")

    /** Brands that are also ordinary words: as a subdomain they need a familiar ending after them. */
    private val ORDINARY_WORDS = setOf("apple", "amazon", "caixa", "outlook", "nos", "financas", "continente")

    /** As a subdomain these are often a real partner page or a team, as in "dhl.shop.example". */
    private const val MAX_ACRONYM = 3

    /** One letter away from these there are ordinary words and names ("continent", "morten"). */
    private val NO_TYPOS = setOf("financas", "continente", "worten")

    /** Words that fake pages put next to a brand, as in "paypal-login". */
    private val BAIT_WORDS = setOf(
        "login", "signin", "secure", "security", "verify", "account", "support", "update", "confirm",
        "password", "pay", "bank",
        "pagamento", "confirmar", "validar", "seguro", "entrega", "cliente",
        "entregas", "encomenda", "encomendas", "envio", "taxa", "taxas", "alfandega", "reembolso", "fatura",
        "multa", "atualizar", "tracking", "delivery", "parcel",
    )

    /** Bait that also counts without a hyphen, as in "cttentrega"; "applepay" or "googlesupport" would be real. */
    private val JOINED_BAIT = BAIT_WORDS - setOf("secure", "security", "account", "support", "update", "pay", "bank", "tracking")

    /** Japanese and Korean normally write these scripts together. */
    private val JAPANESE = setOf(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
    )
    private val KOREAN = setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HANGUL)

    /** Labels used before a country code, as in "example.com.pt" or "example.co.uk". */
    private val SECOND_LEVEL = setOf("com", "co", "net", "org", "gov", "edu")

    /** Endings that make "brand.ending" read like the brand's own address. */
    private val FAMILIAR_ENDINGS = setOf("com", "net", "org", "pt")

    /** Cheap endings where scams are common. A brand's own site is not there. */
    private val ODD_ENDINGS = setOf(
        "top", "xyz", "icu", "cfd", "sbs", "click", "buzz", "cyou", "rest", "vip", "monster", "quest",
    )

    /** Characters often used in place of letters: 0 for o, 1 for l, and so on. */
    private val SUBSTITUTES = mapOf('0' to 'o', '1' to 'l', '3' to 'e', '5' to 's', '4' to 'a')

    /** [domain] must be an ASCII (punycode) domain as produced by [TargetNormalizer]. */
    fun detect(domain: String): LookalikeWarning? {
        val labels = domain.lowercase().split('.')
        if (labels.size < 2) return null
        return alphabetWarning(domain, labels) ?: brandWarning(domain, labels)
    }

    private fun alphabetWarning(domain: String, labels: List<String>): LookalikeWarning? {
        if (labels.none { it.startsWith(PUNYCODE_PREFIX) }) return null
        val shown = runCatching { IDN.toUnicode(domain) }.getOrDefault(domain)
        val scriptsPerLabel = shown.split('.').map { scriptsOf(it) }
        return when {
            scriptsPerLabel.any { isMixed(it) } -> LookalikeWarning(LookalikeKind.MIXED_ALPHABETS, shown)
            scriptsPerLabel.any { s -> s.any { it != Character.UnicodeScript.LATIN } } ->
                LookalikeWarning(LookalikeKind.OTHER_ALPHABET, shown)
            else -> null // accents only (cafe with an accent): ordinary international name
        }
    }

    /** COMMON and INHERITED characters belong to no single alphabet (the Japanese long vowel mark). */
    private fun scriptsOf(label: String): Set<Character.UnicodeScript> = label
        .filter { it.isLetter() }
        .map { Character.UnicodeScript.of(it.code) }
        .filter { it != Character.UnicodeScript.COMMON && it != Character.UnicodeScript.INHERITED }
        .toSet()

    private fun isMixed(scripts: Set<Character.UnicodeScript>): Boolean =
        scripts.size > 1 && !JAPANESE.containsAll(scripts) && !KOREAN.containsAll(scripts)

    private fun brandWarning(domain: String, labels: List<String>): LookalikeWarning? {
        val twoPartEnding = labels.size >= 3 && labels.last().length == 2 && labels[labels.size - 2] in SECOND_LEVEL
        val nameIndex = labels.size - if (twoPartEnding) 3 else 2
        val name = labels[nameIndex]
        val brand = if (name in BRANDS) {
            when {
                // "paypal.top": the name is right, but the ending is not one the brand uses.
                labels.last() in ODD_ENDINGS && name !in ORDINARY_WORDS -> name
                // "paypal-login.github.io": the brand-named domain is a free host, so judge the page's own name.
                KnownHosts.isFreeHost(domain) ->
                    labels.take(nameIndex).firstNotNullOfOrNull { brandWithBait(plainText(unaccented(it))) }
                else -> null
            }
        } else {
            // One letter from a brand is common under "gov", where the names are official.
            val official = labels.size >= 3 && labels[labels.size - 2] == "gov"
            similarBrand(unaccented(name), typos = !official)
                ?: brandInSubdomains(labels.take(nameIndex).map(::unaccented))
        } ?: return null
        return LookalikeWarning(LookalikeKind.SIMILAR_TO_BRAND, domain, brand)
    }

    /**
     * "paypal.evil.net": a subdomain shows a brand, but the domain is another one. A brand that is an
     * ordinary word counts only when it reads like an address, as in "caixa.pt.evil.net".
     */
    private fun brandInSubdomains(subdomains: List<String>): String? {
        subdomains.forEachIndexed { index, label ->
            val plain = plainText(label)
            val readsLikeAddress = subdomains.getOrNull(index + 1) in FAMILIAR_ENDINGS
            val distinctive = plain !in ORDINARY_WORDS && plain.length > MAX_ACRONYM
            if (plain in BRANDS && (distinctive || readsLikeAddress)) return plain
            brandWithBait(plain)?.let { return it }
        }
        return null
    }

    /** "p\u00e1ypal" reads as "paypal": accents and the dotless i are dropped. */
    private fun unaccented(label: String): String {
        if (!label.startsWith(PUNYCODE_PREFIX)) return label
        val shown = runCatching { IDN.toUnicode(label) }.getOrDefault(label)
        return Normalizer.normalize(shown, Normalizer.Form.NFD)
            .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
            .replace('\u0131', 'i')
    }

    /** The name with the usual look-alike characters turned back into letters. */
    private fun plainText(name: String): String =
        name.map { SUBSTITUTES[it] ?: it }.joinToString("").replace("rn", "m").replace("vv", "w")

    private fun similarBrand(name: String, typos: Boolean): String? {
        val plain = plainText(name)
        if (plain in BRANDS) return plain
        if (typos && plain !in REAL_NAMES) {
            BRANDS.firstOrNull { it.length >= MIN_BRAND_FOR_TYPO && it !in NO_TYPOS && oneEditApart(plain, it) }?.let { return it }
        }
        return brandWithBait(plain)
    }

    /** "paypal-login", "secure-paypal", "cttentrega": the brand is one word of a longer name, next to a bait word. */
    private fun brandWithBait(plain: String): String? {
        val words = plain.split('-')
        words.forEach { word ->
            BRANDS.firstOrNull { word.removePrefix(it) in JOINED_BAIT && word.startsWith(it) || word.removeSuffix(it) in JOINED_BAIT && word.endsWith(it) }
                ?.let { return it }
        }
        if (words.none { it in BAIT_WORDS }) return null
        return words.firstOrNull { it in BRANDS }
    }

    /** true if the texts differ by exactly one insertion, deletion or substitution. */
    internal fun oneEditApart(a: String, b: String): Boolean {
        if (a == b || kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return when {
            a.length == b.length -> a.substring(i + 1) == b.substring(i + 1)
            a.length > b.length -> a.substring(i + 1) == b.substring(i)
            else -> a.substring(i) == b.substring(i + 1)
        }
    }

    /** English sentence for the shared report. */
    fun describe(w: LookalikeWarning, texts: Texts): String = when (w.kind) {
        LookalikeKind.MIXED_ALPHABETS -> texts.get(R.string.report_lookalike_mixed, w.shown)
        LookalikeKind.OTHER_ALPHABET -> texts.get(R.string.report_lookalike_other, w.shown)
        LookalikeKind.SIMILAR_TO_BRAND -> texts.get(R.string.report_lookalike_brand, w.brand.orEmpty())
    }
}
