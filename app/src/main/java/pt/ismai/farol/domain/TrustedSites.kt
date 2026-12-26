package pt.ismai.farol.domain

import java.net.URLDecoder
import pt.ismai.farol.util.linkHost

/** A site whose links open without a question. [host] has no "www.": both forms are the same site. */
data class TrustedSite(
    val host: String,
    val withSubdomains: Boolean = false,
    /** Chosen although Farol found serious problems: they do not bring the question back. */
    val evenIfCritical: Boolean = false,
)

/** What the list of trusted sites says about one link. */
sealed interface LinkTrust {
    data object None : LinkTrust

    data class Trusted(val site: TrustedSite) : LinkTrust

    /** The site is trusted, but the link carries the address of another one; [host] is null if it cannot be read. */
    data class LeadsElsewhere(val host: String?) : LinkTrust

    /** Trusted as a subdomain, but Farol could not tell whether it sends visitors to another site. */
    data object Unconfirmed : LinkTrust
}

object TrustedSites {
    private const val SEPARATOR = ' '
    private const val SUBDOMAINS = "subdomains"
    private const val CRITICAL = "critical"
    private const val WWW = "www."

    /** The longest list, as text, that the account accepts. */
    const val MAX_LENGTH = 10_000

    /** More layers of encoding than this only make sense to hide something. */
    private const val MAX_DECODING = 4

    /** Under these, like under "github.io", each name belongs to somebody else. A short list. */
    private val SHARED = setOf(
        "amazonaws.com", "cloudfront.net", "azurewebsites.net", "windows.net", "appspot.com", "run.app",
        "googleusercontent.com", "r2.dev", "surge.sh", "myshopify.com",
    )

    /** "com.pt" and "co.uk" are endings, not sites. */
    private val ENDINGS = setOf("com", "co", "net", "org")

    /** A web address inside another one: "https://", or the "//site" that redirects also accept. */
    private val INNER_ADDRESS = Regex("""(?:https?:|(?<==))[/\\]+[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    /** The name kept in the list for [target], which comes from [TargetNormalizer]. */
    fun hostOf(target: String): String =
        target.removePrefix(WWW).takeIf { '.' in it } ?: target

    /** A short link hides where it leads, and on some hosts anybody has a page: trusting them says nothing. */
    fun canTrust(target: String): Boolean = !KnownHosts.isShortener(target) && !KnownHosts.hasPagesOfAnyone(target)

    /** Whether everything under [target] belongs to the same owner, as far as Farol can tell. */
    fun canIncludeSubdomains(target: String): Boolean {
        val host = hostOf(target)
        val labels = host.split('.')
        val isIp = labels.all { label -> label.all(Char::isDigit) }
        val isEnding = labels.size == 2 && labels[1].length == 2 && labels[0] in ENDINGS
        return !isIp && !isEnding && !isOfSomebodyElse("page.$host")
    }

    /** The entry that covers [target]: the site itself before one that covers it as a subdomain. */
    fun find(target: String, sites: Collection<TrustedSite>): TrustedSite? {
        val host = hostOf(target)
        return sites.firstOrNull { it.host == host }
            ?: sites.firstOrNull { it.withSubdomains && host.endsWith(".${it.host}") && !isOfSomebodyElse(host) }
    }

    /** [target] is the site [link] leads to, or null if Farol could not read it. */
    fun check(link: String, target: String?, sites: Collection<TrustedSite>): LinkTrust {
        val outer = linkHost(link)
        // Two readings of the same link must agree, and a name before "@" is there to mislead.
        if (target == null || outer.hasUserInfo || outer.host?.removeSuffix(".") != target) return LinkTrust.None
        val site = find(target, sites) ?: return LinkTrust.None
        val inner = innerHosts(link) ?: return LinkTrust.LeadsElsewhere(null)
        val strangers = inner.filter { it == null || (hostOf(it) != hostOf(target) && find(it, sites) == null) }
        return if (strangers.isEmpty()) LinkTrust.Trusted(site) else LinkTrust.LeadsElsewhere(strangers.first())
    }

    /**
     * The sites named after the host, as in "google.com/url?q=https://other.example": many sites pass
     * the visitor on to them. Each layer of encoding is read, because sites undo a different number.
     * Null if there are too many layers.
     */
    private fun innerHosts(link: String): List<String?>? {
        var text = link.substringAfter("://", "").dropWhile { it !in "/?#\\" }
        val found = mutableListOf<String?>()
        repeat(MAX_DECODING) {
            INNER_ADDRESS.findAll(text).forEach { match ->
                // A scheme is put back where there was none, so the host is read the same way.
                val address = if (match.value.startsWith("http", ignoreCase = true)) match.value else "https:" + match.value
                found += linkHost(address).host?.removeSuffix(".")
            }
            val decoded = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)
            if (decoded == text) return found
            text = decoded
        }
        return null
    }

    private fun isOfSomebodyElse(host: String): Boolean =
        KnownHosts.isFreeHost(host) || SHARED.any { host.endsWith(".$it") }

    /** The whole list as one text, the way it is saved; the security rules check this same shape. */
    fun encode(sites: Collection<TrustedSite>): String = sites.joinToString(",") { site ->
        listOfNotNull(site.host, SUBDOMAINS.takeIf { site.withSubdomains }, CRITICAL.takeIf { site.evenIfCritical })
            .joinToString(SEPARATOR.toString())
    }

    /** Never trusts what was saved more than the screens would: anything they refuse is dropped. */
    fun decode(text: String): List<TrustedSite> = text.split(',').mapNotNull { entry ->
        val parts = entry.split(SEPARATOR)
        val host = parts.first()
        if (TargetNormalizer.parse(host)?.value != host || hostOf(host) != host || !canTrust(host)) return@mapNotNull null
        TrustedSite(host, SUBDOMAINS in parts && canIncludeSubdomains(host), CRITICAL in parts)
    }.distinctBy { it.host }
}
