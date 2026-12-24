package pt.ismai.farol.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import java.time.Instant
import java.time.LocalDate
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.data.remote.DnsApi
import pt.ismai.farol.data.remote.HttpChecker
import pt.ismai.farol.data.remote.InternetDbApi
import pt.ismai.farol.data.remote.IpifyApi
import pt.ismai.farol.data.remote.PtRegistration
import pt.ismai.farol.data.remote.PtWhois
import pt.ismai.farol.data.remote.RdapApi
import pt.ismai.farol.data.remote.VirusTotalApi
import pt.ismai.farol.data.remote.dto.DnsRecord
import pt.ismai.farol.data.remote.dto.DnsResponse
import pt.ismai.farol.data.remote.dto.InternetDbResponse
import pt.ismai.farol.data.remote.dto.IpifyResponse
import pt.ismai.farol.data.remote.dto.RdapDomain
import pt.ismai.farol.data.remote.dto.RdapIp
import pt.ismai.farol.data.remote.dto.VirusTotalDomain
import pt.ismai.farol.data.repository.AnalysisRepositoryImpl
import pt.ismai.farol.data.repository.Checkers
import pt.ismai.farol.data.repository.DataTexts
import pt.ismai.farol.data.repository.InMemoryAnalysisStore
import pt.ismai.farol.data.repository.daysRemaining
import pt.ismai.farol.data.repository.freshResult
import pt.ismai.farol.domain.Cloudflare
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.util.NetworkStatus
import retrofit2.Response
import pt.ismai.farol.domain.model.ConnectionType
import pt.ismai.farol.TestTexts

/** One test per audit finding of the scoring, network and repository code. */
class AuditCoreTest {

    private object Texts : DataTexts {
        override val timeout = "timeout"
        override val error = "error"
        override val noRdap = "no rdap"
        override val noIp = "no ip"
        override val blockedAddress = "blocked"
        override val noHeaders = "no headers"
        override fun redirected(host: String) = "redirected to $host"
        override val noDns = "no dns"
        override fun mxWith(servers: String) = "mx $servers"
        override val mxNone = "no mx"
        override val noReputationKey = "no key"
        override val unknownToVirusTotal = "unknown to vt"
        override val virusTotalQuota = "vt quota"
        override val virusTotalKeyRejected = "vt key rejected"
        override val rateLimited = "rate limited"
        override val registryDown = "registry down"
        override val siteRefused = "site refused"
        override val localDnsBlocked = "local dns"
        override val noAddress = "no address"
        override val oldTls = "old tls"
        override val noExposureData = "no exposure data"
    }

    private val goodHeaders = mapOf(
        "Strict-Transport-Security" to "max-age=31536000",
        "Content-Security-Policy" to "default-src 'self'",
        "X-Content-Type-Options" to "nosniff",
        "X-Frame-Options" to "DENY",
        "Referrer-Policy" to "no-referrer",
    )

    /** The network of one test: every answer can be changed. */
    private inner class World {
        val txt = mutableMapOf<String, List<String>>()
        val mx = mutableSetOf<String>()
        val caa = mutableSetOf<String>()
        /** DNS status returned for every type except A. */
        var dnsStatus = 0
        var site: (String) -> Pair<Int, String?> = { 200 to null }
        var siteError: (String) -> IOException? = { null }
        val visited = mutableListOf<String>()
        var internetDb: () -> Response<InternetDbResponse> = { Response.success(InternetDbResponse(ports = listOf(443))) }
        var rdapDomain: () -> Response<RdapDomain> = { Response.success(RdapDomain()) }
        var ptRegistration: PtRegistration? = null
        val rdapIps = mutableListOf<String>()

        private val dns = object : DnsApi {
            override suspend fun resolve(name: String, type: String, dnssecOk: Boolean?): Response<DnsResponse> {
                val status = if (type == DnsApi.TYPE_A) 0 else dnsStatus
                val answers = if (status != 0) {
                    null
                } else {
                    when (type) {
                        DnsApi.TYPE_A -> listOf(DnsRecord(name, 1, "93.184.216.34"))
                        DnsApi.TYPE_TXT -> txt[name]?.map { DnsRecord(name, 16, "\"$it\"") }
                        DnsApi.TYPE_MX -> if (name in mx) listOf(DnsRecord(name, 15, "10 mail.example.com.")) else null
                        DnsApi.TYPE_CAA -> if (name in caa) listOf(DnsRecord(name, 257, "0 issue \"ca.org\"")) else null
                        else -> null
                    }
                }
                return Response.success(DnsResponse(status = status, answers = answers))
            }
        }
        private val internetDbApi = object : InternetDbApi {
            override suspend fun lookup(ip: String) = internetDb()
        }
        private val ipify = object : IpifyApi {
            override suspend fun myIp(format: String) = Response.success(IpifyResponse("8.8.8.8"))
        }
        private val rdap = object : RdapApi {
            override suspend fun domain(domain: String) = rdapDomain()
            override suspend fun ip(ip: String): Response<RdapIp> {
                rdapIps += ip
                return Response.success(RdapIp(name = "EXAMPLE-NET", country = "PT"))
            }
        }
        private val virusTotal = object : VirusTotalApi {
            override suspend fun domain(apiKey: String, domain: String): Response<VirusTotalDomain> =
                Response.error(404, "".toResponseBody())
        }
        private val okHttp = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            visited += url
            siteError(url)?.let { throw it }
            val (code, location) = site(url)
            okhttp3.Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("x").body("".toResponseBody())
                .apply {
                    if (location != null) header("Location", location)
                    // Only the real site sends the good headers, never a redirect.
                    if (code == 200) goodHeaders.forEach { (name, value) -> header(name, value) }
                }
                .build()
        }.build()

        val store = InMemoryAnalysisStore()
        val repo = AnalysisRepositoryImpl(
            Checkers(
                dns, internetDbApi, ipify, rdap, HttpChecker(okHttp), virusTotal, { "" }, Texts,
                PtWhois { ptRegistration }, TestTexts,
                object : pt.ismai.farol.data.remote.CveDbApi {
                    override suspend fun cve(id: String) = error("not used")
                },
            ) { Instant.parse("2026-01-11T12:00:00Z") },
            object : NetworkStatus {
                override fun hasInternet() = true
                override fun connectionType() = ConnectionType.WIFI
            },
            Texts,
            store,
            TestTexts,
        ) { 1_000_000L }

        suspend fun analyze(target: String): AnalysisProgress = repo.analyze(target, force = true).last()
    }

    private fun AnalysisProgress.check(id: String): Check = completed.first { it.id == id }

    private fun noRecord(): Response<InternetDbResponse> = Response.error(404, "".toResponseBody())

    @Test fun c1_ipUnknownToInternetDb_hasNoScore() = runTest {
        val world = World().apply { internetDb = { noRecord() } }
        val result = world.analyze("8.8.8.8")
        assertEquals(CheckState.UNAVAILABLE, result.check(CheckId.EXPOSURE).state)
        assertNull(result.score)
    }

    @Test fun c1_domainWhoseSiteDoesNotAnswer_hasNoScore() = runTest {
        val world = World().apply { siteError = { SocketTimeoutException("timeout") } }
        assertNull(world.analyze("example.com").score)
    }

    @Test fun c1_redirectToAPrivateAddress_capsTheScore() = runTest {
        val world = World().apply { site = { 301 to "https://127.0.0.1/" } }
        world.txt["example.com"] = listOf("v=spf1 -all")
        world.txt["_dmarc.example.com"] = listOf("v=DMARC1; p=reject")
        val result = world.analyze("example.com")
        assertEquals(listOf("https://example.com/"), world.visited)
        assertTrue("score ${result.score}", result.score == null || result.score!! <= 60)
    }

    @Test fun c2_redirectToAnotherDomain_borrowsNothingFromIt() = runTest {
        val world = World().apply {
            site = { url -> if (url.contains("evil.example.com")) 301 to "https://good.example.org/" else 200 to null }
        }
        world.txt["evil.example.com"] = listOf("v=spf1 -all")
        world.txt["_dmarc.example.com"] = listOf("v=DMARC1; p=reject")
        val result = world.analyze("evil.example.com")
        assertEquals(listOf("https://evil.example.com/"), world.visited)
        assertEquals(0, result.check(CheckId.HEADERS).points)
        assertTrue("score ${result.score}", result.score!! <= 60)
        assertTrue(result.completed.any { it.detail.contains("good.example.org") })
    }

    @Test fun c2_redirectInsideTheSameDomain_isStillFollowed() = runTest {
        val world = World().apply {
            site = { url -> if (url == "https://example.com/") 301 to "https://www.example.com/" else 200 to null }
        }
        assertEquals(20, world.analyze("example.com").check(CheckId.HEADERS).points)
    }

    @Test fun a1_servfailIsNotAMissingRecord() = runTest {
        val world = World().apply { dnsStatus = 2 }
        val result = world.analyze("example.com")
        assertEquals(CheckState.UNAVAILABLE, result.check(CheckId.EMAIL).state)
        assertFalse(result.check(CheckId.DNS_SIGNALS).summary.contains("CAA"))
        assertFalse(result.check(CheckId.DNS_SIGNALS).summary.contains("IPv6"))
    }

    @Test fun a2_aResetConnectionIsNotABadCertificate() = runTest {
        val world = World().apply { siteError = { SSLException("Connection reset by peer") } }
        assertEquals(CheckState.UNAVAILABLE, world.analyze("example.com").check(CheckId.CERTIFICATE).state)
        world.siteError = { SSLHandshakeException("Connection closed by peer") }
        assertEquals(CheckState.UNAVAILABLE, world.analyze("example.com").check(CheckId.CERTIFICATE).state)
    }

    @Test fun a2_aHandshakeRefusedForTheCertificateStillFails() = runTest {
        val world = World().apply {
            siteError = { SSLHandshakeException("bad").apply { initCause(CertificateException("expired")) } }
        }
        assertEquals(CheckState.FAIL, world.analyze("example.com").check(CheckId.CERTIFICATE).state)
    }

    @Test fun a2_aBadCertificateOnALaterHopIsNotBlamedOnTheTypedDomain() = runTest {
        val world = World().apply {
            site = { 301 to "https://www.example.com/" }
            siteError = { url ->
                if (url.contains("www.")) SSLHandshakeException("bad").apply { initCause(CertificateException("x")) } else null
            }
        }
        assertNotEquals(CheckState.FAIL, world.analyze("example.com").check(CheckId.CERTIFICATE).state)
    }

    @Test fun a6_wwwAndTheBareDomainGetTheSameEmailResult() = runTest {
        val world = World()
        world.txt["example.com"] = listOf("v=spf1 -all")
        world.txt["_dmarc.example.com"] = listOf("v=DMARC1; p=reject; sp=none")
        world.txt["_mta-sts.example.com"] = listOf("v=STSv1; id=1")
        world.mx += "example.com"
        val bare = world.analyze("example.com").check(CheckId.EMAIL)
        val www = world.analyze("www.example.com").check(CheckId.EMAIL)
        assertEquals(bare.points, www.points)
        assertEquals(bare.detail, www.detail)
    }

    @Test fun m5_twoSpfRecordsDoNotCount() = runTest {
        val world = World()
        world.txt["example.com"] = listOf("v=spf1 -all", "v=spf1 include:other.example -all")
        assertEquals(0, world.analyze("example.com").check(CheckId.EMAIL).points)
    }

    @Test fun m5_dmarcWithSpacesIsFound() = runTest {
        val world = World()
        world.txt["_dmarc.example.com"] = listOf("v = DMARC1; p = reject")
        assertEquals(12, world.analyze("example.com").check(CheckId.EMAIL).points)
    }

    @Test fun m12_privateOrReservedAddressesAreRefused() = runTest {
        for (ip in listOf("192.168.1.1", "192.0.2.5", "127.0.0.1")) {
            val world = World()
            val error = runCatching { world.repo.analyze(ip).toList() }.exceptionOrNull()
            assertTrue("$ip should be refused", error is FarolException)
            assertTrue(world.rdapIps.isEmpty())
        }
    }

    @Test fun m13_rdapTimeoutStillAsksThePtRegistry() = runTest {
        val world = World().apply {
            rdapDomain = { throw SocketTimeoutException("timeout") }
            ptRegistration = PtRegistration(LocalDate.of(2020, 1, 1), null)
        }
        assertEquals(CheckState.OK, world.analyze("example.pt").check(CheckId.AGE).state)
    }

    @Test fun low_caaIsInheritedFromAnyParent() = runTest {
        val world = World()
        world.caa += "example.com"
        assertTrue(world.analyze("a.b.c.d.example.com").check(CheckId.DNS_SIGNALS).summary.contains("CAA set"))
    }

    @Test fun low_aResultDatedInTheFutureIsNotACacheHit() {
        val fromTheFuture = AnalysisResult(
            "a.com", TargetType.DOMAIN,
            listOf(Check(CheckId.EMAIL, "Email", CheckState.OK, "s", "d", 20, 20)), 100, date = 5_000_000L,
        )
        assertNull(freshResult(listOf(fromTheFuture), "a.com", 1_000_000L))
    }

    @Test fun low_aCertificateExpiredHoursAgoHasNegativeDaysLeft() {
        val now = Instant.parse("2026-01-11T12:00:00Z")
        assertEquals(-1L, daysRemaining(now.minusSeconds(7_200), now))
        assertEquals(30L, daysRemaining(now.plusSeconds(30 * 86_400L + 7_200), now))
    }

    @Test fun aDomainWithoutMailServersLosesLessForAMissingSpf() = runTest {
        val noMail = World().analyze("example.com").check(CheckId.EMAIL)
        assertEquals(10, noMail.points)
        assertEquals(CheckState.WARNING, noMail.state)
        val withMail = World().apply { mx += "example.com" }.analyze("example.com").check(CheckId.EMAIL)
        assertEquals(0, withMail.points)
        // An SPF that lets anyone send is a mistake, with or without mail servers.
        val open = World().apply { txt["example.com"] = listOf("v=spf1 +all") }
        assertEquals(0, open.analyze("example.com").check(CheckId.EMAIL).points)
    }

    @Test fun aRefusedRequestSaysNothingAboutTheHeaders() = runTest {
        val world = World().apply { site = { 403 to null } }
        val headers = world.analyze("example.com").check(CheckId.HEADERS)
        assertEquals(CheckState.UNAVAILABLE, headers.state)
        assertEquals("site refused", headers.detail)
    }

    @Test fun aFailedLaterHopLeavesTheHeadersUnknown() = runTest {
        val world = World().apply {
            site = { 301 to "https://www.example.com/" }
            siteError = { url -> if (url.contains("www.")) SocketTimeoutException("timeout") else null }
        }
        val result = world.analyze("example.com")
        assertEquals(CheckState.UNAVAILABLE, result.check(CheckId.HEADERS).state)
        assertEquals(CheckState.OK, result.check(CheckId.CERTIFICATE).state)
    }

    @Test fun anOldTlsSiteSaysWhy() = runTest {
        val world = World().apply { siteError = { SSLHandshakeException("Received fatal alert: protocol_version") } }
        assertEquals("old tls", world.analyze("example.com").check(CheckId.CERTIFICATE).detail)
    }

    @Test fun cloudflarePortsCostNothingOnCloudflareAddresses() {
        assertTrue(Cloudflare.owns("104.16.1.1"))
        assertTrue(Cloudflare.owns("172.67.200.1"))
        assertFalse(Cloudflare.owns("93.184.216.34"))
    }
}
