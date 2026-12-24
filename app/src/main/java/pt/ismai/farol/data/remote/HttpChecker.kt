package pt.ismai.farol.data.remote

import java.io.IOException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Instant
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

private const val MAX_CAUSES = 10
private const val MAX_REDIRECTS = 3
private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

data class HttpResult(
    val certValid: Boolean,
    val issuer: String?,
    val expiresAt: Instant?,
    val headers: Map<String, String>,
    val sslError: String?,
    /** host that sent the headers, after the redirects that were followed (null if the request failed) */
    val finalHost: String? = null,
    /** protocol of the handshake, for example "TLSv1.3" (null if unknown) */
    val tlsVersion: String? = null,
    /** true if the site redirected from HTTPS to a plain HTTP address */
    val downgradedToHttp: Boolean = false,
    /** where the site redirected to, if that was outside the typed domain and so was not followed */
    val redirectedElsewhere: String? = null,
    /** status of the answer the headers came from */
    val status: Int = 200,
    /** true if a redirect inside the site could not be followed, so the headers are only the redirect's */
    val hopFailed: Boolean = false,
    /** start of the certificate's validity */
    val issuedAt: Instant? = null,
)

/**
 * Joins the class name and message of the WHOLE cause chain, so the evaluator recognizes
 * "CertificateExpiredException", "hostname", "trust anchor", etc. even when they sit in an inner cause.
 */
fun describeError(error: Throwable): String {
    val parts = LinkedHashSet<String>()
    var current: Throwable? = error
    var n = 0
    while (current != null && n < MAX_CAUSES) {
        parts += current.javaClass.simpleName
        current.message?.takeIf { it.isNotBlank() }?.let { parts += it }
        val cause = current.cause
        current = if (cause === current) null else cause
        n++
    }
    return parts.joinToString(" | ")
}

/**
 * An HTTPS request to the site: yields the certificate (handshake) and headers.
 *
 * The certificate is always the one of the first answer, that is, of the address that was typed.
 * Redirects are followed here, not by OkHttp, and only inside the same registered domain: at most
 * [MAX_REDIRECTS] hops, HTTPS only. The headers are those of the last answer of that domain, so a
 * site never borrows anything from the place it redirects to.
 *
 * A site that points at a private address is refused with [BlockedAddressException]: host names are
 * checked by [GuardedDns] and literal IP addresses, which skip DNS, by [AddressGuard] before the
 * request.
 */
class HttpChecker(client: OkHttpClient) {
    internal val client = client.newBuilder()
        .dns(GuardedDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * A certificate that is refused is a result (certValid = false). Any other failure of the first
     * request (timeout, reset connection, other TLS errors) propagates to the caller, which reports
     * the checks as unavailable. Cancelling the coroutine cancels the request.
     */
    suspend fun check(domain: String): HttpResult {
        val first = try {
            request("https://$domain".toHttpUrl())
        } catch (e: SSLException) {
            if (!isCertificateProblem(e)) throw e
            return HttpResult(false, null, null, emptyMap(), describeError(e))
        }
        return follow(first)
    }

    private suspend fun follow(first: Response): HttpResult {
        var response = first
        var hops = 0
        while (true) {
            val next = redirectOf(response) ?: break
            if (siteOf(next) != siteOf(first.request.url)) {
                return toResult(first, response, !next.isHttps, next.host)
            }
            if (!next.isHttps) return toResult(first, response, true, null)
            if (hops >= MAX_REDIRECTS) break
            response = try {
                request(next)
            } catch (e: BlockedAddressException) {
                return toResult(first, response, false, next.host)
            } catch (e: IOException) {
                // A later hop that fails says nothing about the certificate already seen.
                return toResult(first, response, false, null).copy(hopFailed = true)
            }
            hops++
        }
        return toResult(first, response, false, null)
    }

    /** Only the status, headers and handshake are used, so the body is closed at once. */
    private suspend fun request(url: HttpUrl): Response {
        if (AddressGuard.isBlockedLiteral(url.host)) throw BlockedAddressException(url.host)
        return client.newCall(Request.Builder().url(url).get().build()).await().also { it.close() }
    }

    private fun redirectOf(response: Response): HttpUrl? =
        if (response.code !in REDIRECT_CODES) {
            null
        } else {
            response.header("Location")?.let { response.request.url.resolve(it) }
        }

    /** "www.example.com" and "example.com" are the same site; an IP address is only itself. */
    private fun siteOf(url: HttpUrl): String = url.topPrivateDomain() ?: url.host

    /** A handshake can also fail because of the network, which says nothing about the certificate. */
    private fun isCertificateProblem(error: SSLException): Boolean = when (error) {
        is SSLPeerUnverifiedException -> true // the certificate is for another name
        is SSLHandshakeException -> generateSequence<Throwable>(error) { it.cause }
            .take(MAX_CAUSES)
            .any { it is CertificateException || it is CertPathValidatorException }
        else -> false
    }

    private fun toResult(first: Response, last: Response, downgraded: Boolean, elsewhere: String?): HttpResult {
        val cert = first.handshake?.peerCertificates?.firstOrNull() as? X509Certificate
        return HttpResult(
            certValid = true,
            issuer = cert?.issuerX500Principal?.name,
            expiresAt = cert?.notAfter?.toInstant(),
            headers = last.headers.names().associate { name ->
                name.lowercase() to last.headers.values(name).joinToString(", ")
            },
            sslError = null,
            finalHost = last.request.url.host,
            tlsVersion = first.handshake?.tlsVersion?.javaName,
            downgradedToHttp = downgraded,
            redirectedElsewhere = elsewhere,
            status = last.code,
            issuedAt = cert?.notBefore?.toInstant(),
        )
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }
}
