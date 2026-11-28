package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.Target
import pt.ismai.farol.domain.model.TargetType
import java.net.IDN
import java.util.Locale

/** Validates and normalizes what the user types (URL, domain or IPv4). */
object TargetNormalizer {
    private val SCHEMES = listOf("https://", "http://")
    /** What ends the authority part of an address; browsers read a backslash as a slash. */
    private val AUTHORITY_END = charArrayOf('/', '?', '#', '\\')
    /** Sharp s, final sigma and the two zero-width joiners. */
    private val BROWSER_DIFFERENCES = charArrayOf('\u00DF', '\u03C2', '\u200C', '\u200D').toSet()
    private val OCTET = Regex("^(0|[1-9][0-9]{0,2})$")
    private val LABEL = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?$")
    private val TLD_LETTERS = Regex("^[a-z]{2,}$")
    private const val PUNYCODE_PREFIX = "xn--"
    private const val IPV4_OCTETS = 4
    private const val OCTET_MAX = 255
    private const val LABEL_MAX = 63
    private const val DOMAIN_MAX = 253
    private const val LABELS_MIN = 2

    /** null if invalid (empty, no dot, invalid characters, IPv6 not supported in the MVP). */
    fun parse(input: String): Target? {
        val host = extractHost(input) ?: return null
        if (isIpv4(host)) return Target(host, TargetType.IP)
        val ascii = toAscii(host) ?: return null
        return if (isDomain(ascii)) Target(ascii, TargetType.DOMAIN) else null
    }

    /**
     * trim, lowercase, no scheme, only the authority (up to the path, query or fragment), without
     * "user:password@" and without the port. The order matters: cutting at ':' first would take
     * "https://paypal.com:443@evil.example" for paypal.com, while a browser opens evil.example.
     */
    private fun extractHost(input: String): String? {
        var text = input.trim().lowercase(Locale.ROOT)
        SCHEMES.firstOrNull { text.startsWith(it) }?.let { text = text.removePrefix(it) }
        val end = text.indexOfAny(AUTHORITY_END)
        if (end >= 0) text = text.substring(0, end)
        text = text.substringAfterLast('@').substringBefore(':').removeSuffix(".")
        return text.ifEmpty { null }
    }

    private fun isIpv4(text: String): Boolean {
        val parts = text.split('.')
        return parts.size == IPV4_OCTETS &&
            parts.all { OCTET.matches(it) && it.toInt() <= OCTET_MAX }
    }

    /**
     * IDN (e.g. accents) -> punycode. null if Java rejects the name, or if it has a character that
     * Java's older rules rewrite and browsers keep: analyzing another domain would be worse than
     * refusing. The "xn--" form of such a name is accepted.
     */
    private fun toAscii(text: String): String? {
        if (text.any { it in BROWSER_DIFFERENCES }) return null
        return try {
            IDN.toASCII(text).lowercase(Locale.ROOT)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun isDomain(text: String): Boolean {
        if (text.length > DOMAIN_MAX) return false
        val labels = text.split('.')
        if (labels.size < LABELS_MIN) return false
        if (labels.any { it.length > LABEL_MAX || !LABEL.matches(it) }) return false
        val tld = labels.last()
        return TLD_LETTERS.matches(tld) || tld.startsWith(PUNYCODE_PREFIX)
    }
}
