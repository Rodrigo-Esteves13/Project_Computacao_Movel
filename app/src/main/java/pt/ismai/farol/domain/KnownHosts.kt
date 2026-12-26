package pt.ismai.farol.domain

/** Short lists of names that change what a result can say. They work offline and are not complete. */
object KnownHosts {
    /** Services where anyone gets a page under the provider's domain in minutes. */
    private val FREE_HOSTS = setOf(
        "web.app", "firebaseapp.com", "github.io", "gitlab.io", "pages.dev", "workers.dev", "netlify.app",
        "vercel.app", "onrender.com", "herokuapp.com", "glitch.me", "weebly.com", "wordpress.com",
        "blogspot.com", "blogspot.pt", "webflow.io", "godaddysites.com", "square.site", "replit.app",
        "repl.co", "ngrok-free.app", "ngrok.io", "trycloudflare.com", "webnode.pt", "webnode.page",
        "wixsite.com", "000webhostapp.com",
    )

    /** The pages of these hosts differ only by path, so the host itself counts. */
    private val PATH_HOSTS = setOf("sites.google.com")

    private val SHORTENERS = setOf(
        "bit.ly", "t.co", "tinyurl.com", "is.gd", "v.gd", "cutt.ly", "rebrand.ly", "goo.gl", "ow.ly",
        "shorturl.at", "t.ly", "tiny.cc", "s.id", "buff.ly", "rb.gy", "shorter.me", "lnkd.in", "qrco.de",
    )

    /** true for a page on a free host, never for the provider's own domain or its "www.". */
    fun isFreeHost(domain: String): Boolean =
        domain in PATH_HOSTS || FREE_HOSTS.any { domain.endsWith(".$it") && domain != "www.$it" }

    /** Everybody's pages share this very name, so it says nothing about who made one. */
    fun hasPagesOfAnyone(domain: String): Boolean = domain in PATH_HOSTS

    fun isShortener(domain: String): Boolean = domain.removePrefix("www.") in SHORTENERS
}

/** Cloudflare answers on more web ports than 80, 443, 8080 and 8443, on every site it serves. */
object Cloudflare {
    val WEB_PORTS: Set<Int> = setOf(2052, 2053, 2082, 2083, 2086, 2087, 2095, 2096, 8080, 8443, 8880)

    /** The published IPv4 ranges, as address to prefix length. */
    private val RANGES = listOf(
        "173.245.48.0/20", "103.21.244.0/22", "103.22.200.0/22", "103.31.4.0/22", "141.101.64.0/18",
        "108.162.192.0/18", "190.93.240.0/20", "188.114.96.0/20", "197.234.240.0/22", "198.41.128.0/17",
        "162.158.0.0/15", "104.16.0.0/13", "104.24.0.0/14", "172.64.0.0/13", "131.0.72.0/22",
    ).map { toNumber(it.substringBefore('/'))!! to it.substringAfter('/').toInt() }

    fun owns(ip: String): Boolean {
        val address = toNumber(ip) ?: return false
        return RANGES.any { (base, prefix) -> address shr (32 - prefix) == base shr (32 - prefix) }
    }

    private fun toNumber(ip: String): Long? {
        val parts = ip.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return null
        return parts.fold(0L) { total, part -> total * 256 + part }
    }
}
