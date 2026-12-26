package pt.ismai.farol.data.remote

import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Where a link ends up. */
sealed interface Destination {
    /** No redirect leaves the sites the user trusts. */
    data object Trusted : Destination

    data class Elsewhere(val host: String) : Destination

    /** No answer in time, or one that says nothing. */
    data object Unknown : Destination
}

/**
 * Asks a site where a link leads, before a browser follows it. What comes after "?" or "#" is never
 * sent: it may be a password or a link that works only once. HEAD is used because it asks for no
 * page. It follows redirects only while they stay in trusted sites, so no other site is contacted.
 * A page that moves the visitor on with a script is not noticed.
 */
class RedirectProbe(client: OkHttpClient) {
    private val client = client.newBuilder()
        .dns(GuardedDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun destination(link: String, isTrusted: (host: String) -> Boolean): Destination =
        withTimeoutOrNull(LIMIT_MS) {
            try {
                follow(link, isTrusted)
            } catch (_: IOException) {
                Destination.Unknown
            }
        } ?: Destination.Unknown

    private suspend fun follow(link: String, isTrusted: (String) -> Boolean): Destination {
        var url = link.toHttpUrlOrNull() ?: return Destination.Unknown
        repeat(MAX_HOPS) {
            if (!isTrusted(url.host)) return Destination.Elsewhere(url.host)
            if (AddressGuard.isBlockedLiteral(url.host)) return Destination.Unknown
            val answer = client.newCall(Request.Builder().url(url.bare()).head().build()).await().also { it.close() }
            if (answer.code in NO_HEAD) return Destination.Unknown
            if (answer.code !in REDIRECT_CODES) return Destination.Trusted
            url = answer.header("Location")?.let(url::resolve) ?: return Destination.Unknown
        }
        return Destination.Unknown
    }

    /** Always over HTTPS: on an open network anybody could forge the answer of a plain one. */
    private fun HttpUrl.bare(): HttpUrl {
        val secure = newBuilder().query(null).fragment(null).username("").password("")
        if (!isHttps) secure.scheme("https").port(if (port == HTTP_PORT) HTTPS_PORT else port)
        return secure.build()
    }

    private companion object {
        const val LIMIT_MS = 5_000L
        const val MAX_HOPS = 5
        const val HTTP_PORT = 80
        const val HTTPS_PORT = 443
        /** The site does not answer HEAD, so a redirect could go unnoticed. */
        val NO_HEAD = setOf(400, 405, 501)
    }
}
