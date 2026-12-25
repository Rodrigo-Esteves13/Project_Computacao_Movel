package pt.ismai.farol.data.repository

import pt.ismai.farol.domain.model.CveDetails
import pt.ismai.farol.domain.CveNames
import pt.ismai.farol.data.remote.dto.InternetDbResponse
import pt.ismai.farol.data.remote.CveDbApi
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import javax.net.ssl.SSLException
import com.google.gson.JsonParseException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import pt.ismai.farol.data.remote.AddressGuard
import pt.ismai.farol.data.remote.BlockedAddressException
import pt.ismai.farol.data.remote.DnsApi
import pt.ismai.farol.data.remote.HttpChecker
import pt.ismai.farol.data.remote.InternetDbApi
import pt.ismai.farol.data.remote.PtWhois
import pt.ismai.farol.data.remote.IpifyApi
import pt.ismai.farol.data.remote.RdapApi
import pt.ismai.farol.data.remote.VirusTotalApi
import pt.ismai.farol.data.remote.describeError
import pt.ismai.farol.domain.Cloudflare
import pt.ismai.farol.domain.KnownHosts
import pt.ismai.farol.domain.ScoreRules
import pt.ismai.farol.data.remote.dto.DnsResponse
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.evaluators.AgeEvaluator
import pt.ismai.farol.domain.evaluators.DnsSignalsEvaluator
import pt.ismai.farol.domain.evaluators.CertificateEvaluator
import pt.ismai.farol.domain.evaluators.EmailEvaluator
import pt.ismai.farol.domain.evaluators.EmailExtras
import pt.ismai.farol.domain.evaluators.ExposureEvaluator
import pt.ismai.farol.domain.evaluators.HeadersEvaluator
import pt.ismai.farol.domain.evaluators.IpOwnerEvaluator
import pt.ismai.farol.domain.evaluators.RedirectEvaluator
import pt.ismai.farol.domain.evaluators.ReputationEvaluator
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException
import retrofit2.Response
import pt.ismai.farol.domain.Texts

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_NOT_FOUND = 404
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val DNS_NXDOMAIN = 3
private const val DNS_OK = 0
/** "v=spf1" followed by a space or the end, so that "v=spf10" is something else. */
private val SPF_RECORD = Regex("^v=spf1( |$)", RegexOption.IGNORE_CASE)
/** The DMARC version tag, which may have spaces around "=". */
private val DMARC_RECORD = Regex("^v\\s*=\\s*DMARC1", RegexOption.IGNORE_CASE)
private const val DMARC_DNS_PREFIX = "_dmarc."
private const val MTA_STS_DNS_PREFIX = "_mta-sts."
private const val MTA_STS_PREFIX = "v=STSv1"
private const val TLS_RPT_DNS_PREFIX = "_smtp._tls."
private const val TLS_RPT_PREFIX = "v=TLSRPTv1"
private const val MAX_MX_SHOWN = 5
private const val MAX_CAUSE_DEPTH = 10
private const val PT_SUFFIX = ".pt"
private const val HTTP_ERRORS_FROM = 400
/** How OkHttp, Java and Android name a handshake refused because the TLS version is too old. */
private val OLD_TLS_SIGNS = listOf("protocol_version", "protocol version", "unsupported_protocol")

/** Response body; 429 -> FarolException; other HTTP errors -> null. */
internal fun <T> Response<T>.bodyOrNull(): T? {
    if (code() == HTTP_TOO_MANY_REQUESTS) throw FarolException(ErrorType.RATE_LIMITED)
    return if (isSuccessful) body() else null
}

/** Each function performs one check and returns the domain Evaluator result. */
internal class Checkers(
    private val dns: DnsApi,
    private val internetDb: InternetDbApi,
    private val ipify: IpifyApi,
    private val rdap: RdapApi,
    private val http: HttpChecker,
    private val virusTotal: VirusTotalApi,
    /** The user's own key; empty when there is none: the reputation check is then unavailable. */
    private val virusTotalKey: suspend () -> String,
    private val texts: DataTexts,
    private val ptWhois: PtWhois,
    /** The texts of the check results; [texts] holds the "unavailable" reasons of this file. */
    private val domainTexts: Texts,
    private val cveDb: CveDbApi,
    private val now: () -> Instant = Instant::now,
) {
    private val ageEvaluator = AgeEvaluator(domainTexts)
    private val certificateEvaluator = CertificateEvaluator(domainTexts)
    private val dnsSignalsEvaluator = DnsSignalsEvaluator(domainTexts)
    private val emailEvaluator = EmailEvaluator(domainTexts)
    private val emailExtras = EmailExtras(domainTexts)
    private val exposureEvaluator = ExposureEvaluator(domainTexts)
    private val headersEvaluator = HeadersEvaluator(domainTexts)
    private val ipOwnerEvaluator = IpOwnerEvaluator(domainTexts)
    private val redirectEvaluator = RedirectEvaluator(domainTexts)
    private val reputationEvaluator = ReputationEvaluator(domainTexts)

    /** true when there is a VirusTotal key, whose free quota allows 4 requests per minute. */
    suspend fun hasVirusTotalKey(): Boolean = virusTotalKey().isNotBlank()

    /** First IPv4 (null if none) and whether the answer was DNSSEC-validated (null if it could not tell). */
    class Resolution(val ipv4: String?, val dnssec: Boolean?, val answered: Boolean)

    /** The one A query of an analysis. NXDOMAIN -> DOMAIN_NOT_FOUND. */
    suspend fun resolve(domain: String): Resolution {
        // A portal page, a proxy or an interception answers for dns.google with something else.
        val response = try {
            mapNetworkErrors { dns.resolve(domain, DnsApi.TYPE_A, dnssecOk = true).bodyOrNull() }
        } catch (e: SSLException) {
            throw FarolException(ErrorType.DNS_FAILED, e)
        } catch (e: IOException) {
            throw FarolException(ErrorType.DNS_FAILED, e)
        } catch (e: JsonParseException) {
            throw FarolException(ErrorType.DNS_FAILED, e)
        } ?: throw FarolException(ErrorType.DNS_FAILED)
        if (response.status == DNS_NXDOMAIN) throw FarolException(ErrorType.DOMAIN_NOT_FOUND)
        val answered = response.status == DNS_OK
        return Resolution(firstIpv4(response), response.takeIf { answered }?.authenticated, answered)
    }

    /** The device's public IPv4 as seen from the internet. */
    suspend fun publicIp(): String {
        val ip = mapNetworkErrors { ipify.myIp().bodyOrNull()?.ip }
        return ip ?: throw FarolException(ErrorType.UNKNOWN)
    }

    /** The HTTPS request(s) -> [Certificate, Headers], plus Redirect when the site sends visitors elsewhere. */
    suspend fun certificateAndHeaders(
        domain: String,
        resolved: Resolution? = null,
        rules: ScoreRules = ScoreRules.DEFAULT,
    ): List<Check> {
        val r = try {
            http.check(domain)
        } catch (e: BlockedAddressException) {
            // A public address for dns.google and a private one here: the network's own DNS did it.
            val public = resolved?.ipv4?.let { !AddressGuard.isBlockedLiteral(it) } == true
            return bothUnavailable(if (public) texts.localDnsBlocked else texts.blockedAddress)
        } catch (e: UnknownHostException) {
            if (resolved == null || resolved.ipv4 != null) throw e
            return bothUnavailable(if (resolved.answered) texts.noAddress else texts.noDns)
        } catch (e: SSLException) {
            val error = describeError(e).lowercase()
            if (OLD_TLS_SIGNS.none { it in error }) throw e
            return bothUnavailable(texts.oldTls)
        } catch (e: ConnectException) {
            // Only a refusal says something about the site. A DNS or network failure propagates
            // and leaves the two checks unavailable.
            if (!isRefusal(e)) throw e
            return noHttps()
        }
        val days = daysRemaining(r.expiresAt, now())
        val lifetime = r.issuedAt?.let { daysRemaining(r.expiresAt, it) }
        val cert = judge(rules) {
            certificateEvaluator.evaluate(
                r.certValid, days, issuerName(r.issuer), r.sslError, r.downgradedToHttp, r.tlsVersion, lifetime, it,
            )
        }
        val unreadable = when {
            !r.certValid -> texts.noHeaders
            // The headers of a block or error page are not the site's.
            r.status >= HTTP_ERRORS_FROM -> texts.siteRefused
            r.hopFailed -> texts.error
            else -> null
        }
        val headers = if (unreadable == null) {
            judge(rules) { headersEvaluator.evaluate(r.headers, it) }
        } else {
            Checks.unavailable(domainTexts, CheckId.HEADERS, unreadable)
        }
        val redirect = r.redirectedElsewhere?.let { redirectEvaluator.evaluate(it) }
        return listOfNotNull(cert, withRedirectNote(headers, domain, r.finalHost), redirect)
    }

    /**
     * The check under the user's [rules]. When they are not Farol's, it also keeps what Farol's would
     * give for the same data, so the result can show the recommended score exactly.
     */
    private inline fun judge(rules: ScoreRules, evaluate: (ScoreRules) -> Check): Check {
        val check = evaluate(rules)
        if (rules.sameEvaluation(ScoreRules.DEFAULT)) return check
        val farol = evaluate(ScoreRules.DEFAULT)
        return check.copy(recommended = Check.Judged(farol.state, farol.points, farol.weight, farol.flag))
    }

    private fun bothUnavailable(reason: String) = listOf(
        Checks.unavailable(domainTexts, CheckId.CERTIFICATE, reason),
        Checks.unavailable(domainTexts, CheckId.HEADERS, reason),
    )

    /** The Redirect card of a link shortener. */
    fun shortener(): Check = redirectEvaluator.shortener()

    private fun isRefusal(error: Throwable): Boolean = generateSequence(error) { it.cause }
        .take(MAX_CAUSE_DEPTH)
        .any { it.message?.contains("refused", ignoreCase = true) == true }

    /** If the headers came from another host of the same domain, records it in their detail. */
    private fun withRedirectNote(v: Check, requestedHost: String, finalHost: String?): Check =
        if (finalHost == null || finalHost.equals(requestedHost, ignoreCase = true)) {
            v
        } else {
            v.copy(detail = v.detail + "\n" + texts.redirected(finalHost))
        }

    private fun noHttps() = listOf(
        certificateEvaluator.evaluate(false, null, null, null),
        Checks.unavailable(domainTexts, CheckId.HEADERS, texts.noHeaders),
    )

    /**
     * A registry only knows the registered domain, so that is the one asked (see [registrationHost]).
     * .pt has no RDAP service, so those domains are then asked to the .PT registry.
     * A page on a free host is not asked about: the date would be the provider's.
     * No date -> UNAVAILABLE, saying whether the registry publishes none or did not answer.
     */
    suspend fun age(domain: String, rules: ScoreRules = ScoreRules.DEFAULT): Check {
        if (KnownHosts.isFreeHost(domain)) return ageEvaluator.sharedHost()
        var down = false
        val found = try {
            val answer = ageFromRdap(domain)
            down = answer.down
            answer.days ?: if (domain.endsWith(PT_SUFFIX)) ageFromPtRegistry(domain) else null
        } catch (e: FarolException) {
            return Checks.unavailable(domainTexts, CheckId.AGE, texts.rateLimited)
        }
        return if (found == null) {
            Checks.unavailable(domainTexts, CheckId.AGE, if (down) texts.registryDown else texts.noRdap)
        } else {
            judge(rules) { ageEvaluator.evaluate(found.first, found.second, it) }
        }
    }

    /** [days]: since registration and to expiry (when published). [down]: an error other than "not found". */
    private class RdapAge(val days: Pair<Long, Long?>?, val down: Boolean = false)

    private suspend fun ageFromRdap(domain: String): RdapAge =
        try {
            val response = rdap.domain(registrationHost(domain))
            val body = response.bodyOrNull()
            val days = body?.let {
                daysSinceRegistration(it.events, now())?.let { age -> age to daysUntilExpiry(it.events, now()) }
            }
            RdapAge(days, !response.isSuccessful && response.code() != HTTP_NOT_FOUND)
        } catch (e: FarolException) {
            // Rate limit. As below, .pt still has its own registry to ask.
            if (!domain.endsWith(PT_SUFFIX)) throw e
            RdapAge(null)
        } catch (e: IOException) {
            // For .pt the registry is still to be asked; for the others the failure is reported.
            if (!domain.endsWith(PT_SUFFIX)) throw e
            RdapAge(null)
        }

    private suspend fun ageFromPtRegistry(domain: String): Pair<Long, Long?>? = try {
        val today = now().atZone(ZoneOffset.UTC).toLocalDate()
        ptWhois.lookup(registrationHost(domain))?.let { registration ->
            val age = ChronoUnit.DAYS.between(registration.created, today).coerceAtLeast(0)
            age to registration.expires?.let { ChronoUnit.DAYS.between(today, it) }
        }
    } catch (e: IOException) {
        null
    }

    /** Owner = RDAP registrant (vcard fn/org); if none, the network name. */
    suspend fun ipOwner(ip: String): Check {
        val response = rdap.ip(ip)
        if (response.code() == HTTP_TOO_MANY_REQUESTS) {
            return Checks.unavailable(domainTexts, CheckId.IP_OWNER, texts.rateLimited)
        }
        if (!response.isSuccessful && response.code() != HTTP_NOT_FOUND) {
            return Checks.unavailable(domainTexts, CheckId.IP_OWNER, texts.error)
        }
        val rdapData = response.body()
        val name = registrantName(rdapData?.entities) ?: rdapData?.name
        return ipOwnerEvaluator.evaluate(name, rdapData?.country)
    }

    /**
     * "www." counts as its parent, the same site, in every lookup. SPF of that name, DMARC of it or
     * else of the registered domain, plus the MX: without mail servers a missing SPF costs less.
     * If a TXT query fails, the result is UNAVAILABLE (no penalty).
     */
    suspend fun email(domain: String, rules: ScoreRules = ScoreRules.DEFAULT): Check = try {
        coroutineScope {
            val site = domain.removePrefix("www.").takeIf { '.' in it } ?: domain
            val spf = async { findTxt(listOf(site), SPF_RECORD, "") }
            val dmarcHosts = listOf(site, registrationHost(site)).distinct()
            val dmarc = async { findTxt(dmarcHosts, DMARC_RECORD, DMARC_DNS_PREFIX) }
            val mx = async { queryMx(site) }
            val mtaSts = async { hasTxt(MTA_STS_DNS_PREFIX + site, MTA_STS_PREFIX) }
            val tlsRpt = async { hasTxt(TLS_RPT_DNS_PREFIX + site, TLS_RPT_PREFIX) }
            val found = dmarc.await()
            combineEmail(
                spf.await(), found, found.host != null && found.host != site, mx.await(),
                emailExtras.note(mtaSts.await(), tlsRpt.await()), rules,
            )
        }
    } catch (e: FarolException) {
        Checks.unavailable(domainTexts, CheckId.EMAIL, texts.rateLimited)
    }

    private fun combineEmail(
        spf: TxtResult,
        dmarc: TxtResult,
        dmarcInherited: Boolean,
        mx: List<String>?,
        extras: String?,
        rules: ScoreRules,
    ): Check {
        if (spf.records.isEmpty() && spf.failed || dmarc.records.isEmpty() && dmarc.failed) {
            return Checks.unavailable(domainTexts, CheckId.EMAIL, texts.noDns)
        }
        // Two records of the same kind are an error that receivers answer by ignoring both.
        val evaluated = judge(rules) {
            emailEvaluator.evaluate(
                spf.records.singleOrNull(), dmarc.records.singleOrNull(), dmarcInherited,
                spfDuplicated = spf.records.size > 1, dmarcDuplicated = dmarc.records.size > 1,
                noMail = mx?.isEmpty() == true, rules = it,
            )
        }
        val base = if (extras == null) evaluated else evaluated.copy(detail = evaluated.detail + "\n" + extras)
        val note = when {
            mx == null -> return base
            mx.isEmpty() -> texts.mxNone
            else -> texts.mxWith(mx.take(MAX_MX_SHOWN).joinToString(", "))
        }
        return base.copy(detail = base.detail + "\n" + note)
    }

    /** A usable DNS answer, or null: an HTTP error or a status such as SERVFAIL says nothing about the record. */
    private suspend fun query(name: String, type: String): DnsResponse? =
        dns.resolve(name, type).bodyOrNull()?.takeIf { it.status == DNS_OK || it.status == DNS_NXDOMAIN }

    /** Whether a TXT record with [prefix] exists at [name]; null if the lookup failed (nothing is claimed). */
    private suspend fun hasTxt(name: String, prefix: String): Boolean? = try {
        query(name, DnsApi.TYPE_TXT)?.let { txtWithPrefix(it, prefix) != null }
    } catch (e: IOException) {
        null
    } catch (e: FarolException) {
        null
    }

    /** [host] is where the records were found. */
    private class TxtResult(val records: List<String>, val failed: Boolean, val host: String? = null)

    /** The TXT records matching [record] at [namePrefix]+host, from the first host that has any. */
    private suspend fun findTxt(hosts: List<String>, record: Regex, namePrefix: String): TxtResult {
        var failed = false
        for (host in hosts) {
            val response = query(namePrefix + host, DnsApi.TYPE_TXT)
            if (response == null) {
                failed = true
                continue
            }
            val records = txtRecords(response).filter { record.containsMatchIn(it) }
            if (records.isNotEmpty()) return TxtResult(records, false, host)
        }
        return TxtResult(emptyList(), failed)
    }

    /** Any failure -> null (no note). */
    private suspend fun queryMx(domain: String): List<String>? = try {
        query(domain, DnsApi.TYPE_MX)?.let { mxServers(it) }
    } catch (e: IOException) {
        null
    } catch (e: FarolException) {
        null
    }

    /** InternetDB: known ports and CVEs; null if it has no record of the address (404). */
    suspend fun knownRecord(ip: String): InternetDbResponse? {
        val response = internetDb.lookup(ip)
        if (response.code() == HTTP_NOT_FOUND) return null
        return response.bodyOrNull() ?: throw FarolException(ErrorType.SERVICE_UNREACHABLE)
    }

    /** CVEDB: summary and score of one CVE; null if it has no entry (404). */
    suspend fun cve(id: String): CveDetails? {
        if (!CveNames.isValid(id)) return null
        val response = mapNetworkErrors { cveDb.cve(id) }
        if (response.code() == HTTP_NOT_FOUND) return null
        val body = response.bodyOrNull() ?: throw FarolException(ErrorType.UNKNOWN)
        val version = if (body.cvssV3 != null) 3 else body.cvssVersion?.toInt() ?: 2
        return CveDetails(id, body.summary.orEmpty(), body.cvssV3 ?: body.cvss, version)
    }

    /**
     * No record of the address and InternetDB errors (5xx, 403, 429) make only this check
     * UNAVAILABLE: an unknown address is not a safe one.
     */
    suspend fun exposure(ip: String?, dnsAnswered: Boolean = true, rules: ScoreRules = ScoreRules.DEFAULT): Check {
        if (ip == null) {
            val reason = if (dnsAnswered) texts.noIp else texts.noDns
            return Checks.unavailable(domainTexts, CheckId.EXPOSURE, reason)
        }
        if (AddressGuard.isBlockedLiteral(ip)) return Checks.unavailable(domainTexts, CheckId.EXPOSURE, texts.blockedAddress)
        return try {
            val record = knownRecord(ip)
                ?: return Checks.unavailable(domainTexts, CheckId.EXPOSURE, texts.noExposureData)
            val alsoExpected = if (Cloudflare.owns(ip)) Cloudflare.WEB_PORTS else emptySet()
            judge(rules) {
                exposureEvaluator.evaluate(record.ports.orEmpty(), record.vulns.orEmpty(), it, it.ports + alsoExpected)
            }
        } catch (e: FarolException) {
            val reason = if (e.type == ErrorType.RATE_LIMITED) texts.rateLimited else texts.error
            Checks.unavailable(domainTexts, CheckId.EXPOSURE, reason)
        }
    }

    /**
     * What the VirusTotal engines say about the domain. No key, a rejected key (401), an unknown
     * domain (404) or an exhausted quota (429) make only this check UNAVAILABLE, each with its reason.
     */
    suspend fun reputation(domain: String, rules: ScoreRules = ScoreRules.DEFAULT): Check {
        val key = virusTotalKey()
        if (key.isBlank()) return Checks.unavailable(domainTexts, CheckId.REPUTATION, texts.noReputationKey)
        return try {
            val response = virusTotal.domain(key, domain)
            if (response.code() == HTTP_UNAUTHORIZED) {
                return Checks.unavailable(domainTexts, CheckId.REPUTATION, texts.virusTotalKeyRejected)
            }
            if (response.code() == HTTP_TOO_MANY_REQUESTS) {
                return Checks.unavailable(domainTexts, CheckId.REPUTATION, texts.virusTotalQuota)
            }
            if (response.code() == HTTP_NOT_FOUND) {
                return Checks.unavailable(domainTexts, CheckId.REPUTATION, texts.unknownToVirusTotal)
            }
            val stats = response.bodyOrNull()?.data?.attributes?.stats
                ?: return Checks.unavailable(domainTexts, CheckId.REPUTATION, texts.error)
            judge(rules) { reputationEvaluator.evaluate(stats.malicious, stats.suspicious, it) }
        } catch (e: FarolException) {
            Checks.unavailable(domainTexts, CheckId.REPUTATION, texts.error)
        }
    }

    /**
     * DNSSEC (the resolver's "AD" flag), CAA records and IPv6 support, read through dns.google.
     * A signal that cannot be read stays unknown; a rate limit makes the whole check UNAVAILABLE.
     */
    suspend fun dnsSignals(domain: String, dnssec: Boolean?): Check = try {
        coroutineScope {
            val ipv6 = async { ipv6OrNull(domain) }
            val caa = async { caaOrNull(hostHierarchy(domain)) }
            dnsSignalsEvaluator.evaluate(dnssec, caa.await(), ipv6.await())
        }
    } catch (e: FarolException) {
        Checks.unavailable(domainTexts, CheckId.DNS_SIGNALS, texts.rateLimited)
    }

    private suspend fun ipv6OrNull(domain: String): Boolean? = try {
        query(domain, DnsApi.TYPE_AAAA)?.let { hasIpv6(it) }
    } catch (e: IOException) {
        null
    }

    /** CAA applies to the host and is inherited from its parents, so the first host that has one wins. */
    private suspend fun caaOrNull(hosts: List<String>): Boolean? = try {
        var failed = false
        var found = false
        for (host in hosts) {
            val response = query(host, DnsApi.TYPE_CAA)
            if (response == null) {
                failed = true
            } else if (hasCaa(response)) {
                found = true
                break
            }
        }
        if (found) true else if (failed) null else false
    } catch (e: IOException) {
        null
    }

    /** Unreachable DNS is treated as having no internet; a timeout, as a service that did not answer. */
    private suspend fun <T> mapNetworkErrors(block: suspend () -> T): T = try {
        block()
    } catch (e: UnknownHostException) {
        throw FarolException(ErrorType.NO_INTERNET, e)
    } catch (e: ConnectException) {
        throw FarolException(ErrorType.NO_INTERNET, e)
    } catch (e: InterruptedIOException) {
        // Socket and whole-call timeouts.
        throw FarolException(ErrorType.SERVICE_UNREACHABLE, e)
    }
}
