package pt.ismai.farol.data

import pt.ismai.farol.data.remote.dto.CveDbResponse
import pt.ismai.farol.data.remote.CveDbApi
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import pt.ismai.farol.data.remote.PtRegistration
import pt.ismai.farol.data.remote.PtWhois
import pt.ismai.farol.data.remote.DnsApi
import pt.ismai.farol.data.remote.HttpChecker
import pt.ismai.farol.data.remote.InternetDbApi
import pt.ismai.farol.data.remote.IpifyApi
import pt.ismai.farol.data.remote.RdapApi
import pt.ismai.farol.data.remote.VirusTotalApi
import pt.ismai.farol.data.remote.dto.VirusTotalAttributes
import pt.ismai.farol.data.remote.dto.VirusTotalData
import pt.ismai.farol.data.remote.dto.VirusTotalDomain
import pt.ismai.farol.data.remote.dto.VirusTotalStats
import pt.ismai.farol.data.remote.dto.DnsRecord
import pt.ismai.farol.data.remote.dto.DnsResponse
import pt.ismai.farol.data.remote.dto.InternetDbResponse
import pt.ismai.farol.data.remote.dto.IpifyResponse
import pt.ismai.farol.data.remote.dto.RdapDomain
import pt.ismai.farol.data.remote.dto.RdapIp
import pt.ismai.farol.data.repository.AnalysisRepositoryImpl
import pt.ismai.farol.data.repository.Checkers
import pt.ismai.farol.data.repository.DataTexts
import pt.ismai.farol.data.repository.AnalysisStore
import pt.ismai.farol.data.repository.FAVORITE_GAP_MS
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.data.repository.InMemoryAnalysisStore
import pt.ismai.farol.domain.ANALYSES_IN_HISTORY
import pt.ismai.farol.domain.ANALYSES_PER_TARGET
import pt.ismai.farol.domain.ScoreCalculator
import pt.ismai.farol.data.firestore.AnalysisMapper
import pt.ismai.farol.domain.VerdictLevels
import pt.ismai.farol.domain.wasCritical
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.util.NetworkStatus
import retrofit2.Response
import pt.ismai.farol.domain.model.ConnectionType
import pt.ismai.farol.TestTexts

/** The repository with fake network sources: no Android, no internet. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AnalysisRepositoryTest {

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
        override val noExposureData = "no exposure data"
        override val virusTotalQuota = "vt quota"
        override val virusTotalKeyRejected = "vt key rejected"
        override val rateLimited = "rate limited"
        override val registryDown = "registry down"
        override val siteRefused = "site refused"
        override val localDnsBlocked = "local dns"
        override val noAddress = "no address"
        override val oldTls = "old tls"
    }

    private class FakeNetwork(var online: Boolean = true) : NetworkStatus {
        override fun hasInternet() = online
        override fun connectionType() = ConnectionType.WIFI
    }

    /** Counts calls, so a test can prove that the cache avoided the network. */
    private class Fakes {
        var internetDbCalls = 0
        var cve: () -> Response<CveDbResponse> = { Response.success(CveDbResponse("A flaw.", cvss = 5.0, cvssV3 = 9.8)) }
        val cveAsked = mutableListOf<String>()
        val cveDb = object : CveDbApi {
            override suspend fun cve(id: String): Response<CveDbResponse> {
                cveAsked += id
                return this@Fakes.cve()
            }
        }
        var dnsStatus = 0
        var noIpv4 = false
        var dnsHttpCode = 200
        var dnssec = false
        var ptRegistration: PtRegistration? = null
        var ptFails = false
        val ptAsked = mutableListOf<String>()
        val ptWhois = PtWhois { domain ->
            ptAsked += domain
            if (ptFails) throw java.io.IOException("registry unreachable")
            ptRegistration
        }
        var mtaSts = false
        /** The domain has a mail server, so a missing SPF costs all its points. */
        var mail = false
        /** TXT records by DNS name. */
        var txt: Map<String, String> = emptyMap()
        var siteError: (() -> java.io.IOException)? = null
        var ipv6 = false
        var caa = false
        var internetDb: () -> Response<InternetDbResponse> = { Response.success(InternetDbResponse(ports = listOf(443))) }
        var rdapIp: () -> Response<RdapIp> = { Response.success(RdapIp(name = "EXAMPLE-NET", country = "PT")) }

        val dns = object : DnsApi {
            override suspend fun resolve(name: String, type: String, dnssecOk: Boolean?): Response<DnsResponse> {
                if (dnsHttpCode != 200) return Response.error(dnsHttpCode, "".toResponseBody())
                val answers = when {
                    type == DnsApi.TYPE_TXT && name in txt -> listOf(DnsRecord(name, 16, "\"${txt.getValue(name)}\""))
                    type == DnsApi.TYPE_TXT && mtaSts && name.startsWith("_mta-sts.") ->
                        listOf(DnsRecord(name, 16, "\"v=STSv1; id=1\""))
                    type == DnsApi.TYPE_MX && mail -> listOf(DnsRecord(name, 15, "10 mail.example.com."))
                    type == DnsApi.TYPE_A && !noIpv4 -> listOf(DnsRecord(name, 1, "93.184.216.34"))
                    type == DnsApi.TYPE_AAAA && ipv6 -> listOf(DnsRecord(name, 28, "2606:2800::1"))
                    type == DnsApi.TYPE_CAA && caa -> listOf(DnsRecord(name, 257, "0 issue \"letsencrypt.org\""))
                    else -> null
                }
                return Response.success(DnsResponse(status = dnsStatus, answers = answers, authenticated = dnssec && dnssecOk == true))
            }
        }
        val internetDbApi = object : InternetDbApi {
            override suspend fun lookup(ip: String): Response<InternetDbResponse> {
                internetDbCalls++
                return internetDb()
            }
        }
        val ipify = object : IpifyApi {
            override suspend fun myIp(format: String) = Response.success(IpifyResponse("203.0.113.5"))
        }
        var virusTotalCalls = 0
        var virusTotalKeyUsed: String? = null
        var virusTotal: () -> Response<VirusTotalDomain> = {
            Response.success(VirusTotalDomain(VirusTotalData(VirusTotalAttributes(VirusTotalStats()))))
        }
        val virusTotalApi = object : VirusTotalApi {
            override suspend fun domain(apiKey: String, domain: String): Response<VirusTotalDomain> {
                virusTotalCalls++
                virusTotalKeyUsed = apiKey
                return virusTotal()
            }
        }
        val rdapDomains = mutableListOf<String>()
        val rdap = object : RdapApi {
            override suspend fun domain(domain: String): Response<RdapDomain> {
                rdapDomains += domain
                return Response.success(RdapDomain())
            }
            override suspend fun ip(ip: String): Response<RdapIp> = rdapIp()
        }
    }

    private class Setup(
        val repo: AnalysisRepositoryImpl,
        val store: AnalysisStore,
        val fakes: Fakes,
        val network: FakeNetwork,
        val clock: LongArray,
    )

    private fun setup(
        virusTotalKey: String = "",
        store: AnalysisStore = InMemoryAnalysisStore(),
        scoreSettings: suspend () -> ScoreSettings = { ScoreSettings.RECOMMENDED },
    ): Setup {
        val fakes = Fakes()
        val network = FakeNetwork()
        val clock = longArrayOf(1_000_000L)
        // The site answers 200 with no certificate details, which counts as a valid connection.
        val okHttp = OkHttpClient.Builder().addInterceptor { chain ->
            fakes.siteError?.let { throw it() }
            okhttp3.Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("".toResponseBody()).build()
        }.build()
        val checkers = Checkers(
            fakes.dns, fakes.internetDbApi, fakes.ipify, fakes.rdap, HttpChecker(okHttp),
            fakes.virusTotalApi, { virusTotalKey }, Texts, fakes.ptWhois, TestTexts, fakes.cveDb,
        ) { java.time.Instant.parse("2026-01-11T12:00:00Z") }
        val repo = AnalysisRepositoryImpl(checkers, network, Texts, store, TestTexts, scoreSettings) { clock[0] }
        return Setup(repo, store, fakes, network, clock)
    }

    private suspend fun failure(block: suspend () -> Unit): FarolException {
        try {
            block()
        } catch (e: FarolException) {
            return e
        }
        fail("expected a FarolException")
        throw IllegalStateException()
    }

    @Test fun ipAnalysis_emitsProgressThenSavesTheResult() = runTest {
        val s = setup()
        val emitted = s.repo.analyze("8.8.8.8").toList()
        val first = emitted.first()
        val last = emitted.last()
        assertEquals(listOf(CheckId.EXPOSURE, CheckId.IP_OWNER), first.pending)
        assertTrue(first.completed.isEmpty())
        assertTrue(last.finished)
        assertTrue(last.pending.isEmpty())
        assertEquals(TargetType.IP, last.type)
        assertNotNull(last.score)
        assertEquals(1, s.store.analyses.first().size)
        assertNotNull(last.analysisId)
    }

    @Test fun secondAnalysisWithinTenMinutes_comesFromTheCache() = runTest {
        val s = setup()
        s.repo.analyze("8.8.8.8").last()
        val callsAfterFirst = s.fakes.internetDbCalls
        s.clock[0] += 9 * 60 * 1000L
        val cached = s.repo.analyze("8.8.8.8").toList()
        assertEquals(1, cached.size)
        assertTrue(cached.single().fromCache)
        // The date of the original analysis travels with the cached data (shown as "Data from ...").
        assertEquals(s.store.analyses.first().single().date, cached.single().date)
        assertEquals(callsAfterFirst, s.fakes.internetDbCalls)
    }

    @Test fun cacheExpiresAfterTenMinutes_andForceSkipsIt() = runTest {
        val s = setup()
        s.repo.analyze("8.8.8.8").last()
        s.clock[0] += 11 * 60 * 1000L
        val fresh = s.repo.analyze("8.8.8.8").last()
        assertFalse(fresh.fromCache)
        assertEquals(null, fresh.date)
        assertFalse(s.repo.analyze("8.8.8.8", force = true).last().fromCache)
        assertEquals(3, s.store.analyses.first().size)
    }

    private suspend fun certificateWhenTheSiteFails(error: java.io.IOException): CheckState {
        val s = setup()
        s.fakes.siteError = { error }
        return s.repo.analyze("example.com").last().completed.first { it.id == CheckId.CERTIFICATE }.state
    }

    @Test fun onlyARefusedConnectionMeansNoHttps() = runTest {
        assertEquals(CheckState.FAIL, certificateWhenTheSiteFails(java.net.ConnectException("Connection refused")))
        assertEquals(
            CheckState.UNAVAILABLE,
            certificateWhenTheSiteFails(java.net.ConnectException("connect failed: ENETUNREACH (Network is unreachable)")),
        )
        assertEquals(CheckState.UNAVAILABLE, certificateWhenTheSiteFails(java.net.UnknownHostException("example.com")))
    }

    private suspend fun emailSummary(typed: String, txt: Map<String, String>): Pair<String, Int> {
        val s = setup()
        s.fakes.txt = txt
        s.fakes.mail = true
        val email = s.repo.analyze(typed).last().completed.first { it.id == CheckId.EMAIL }
        return email.summary to email.points
    }

    @Test fun spfIsNotInheritedFromAParentDomain_exceptForWww() = runTest {
        val spf = mapOf("example.com" to "v=spf1 -all")
        assertEquals(0, emailSummary("mail.example.com", spf).second)
        assertEquals(8, emailSummary("www.example.com", spf).second)
    }

    @Test fun anInheritedDmarcRecordUsesItsSubdomainPolicy() = runTest {
        val records = mapOf("_dmarc.example.com" to "v=DMARC1; p=reject; sp=none")
        assertEquals(12, emailSummary("example.com", records).second)
        assertEquals(6, emailSummary("mail.example.com", records).second)
    }

    @Test fun invalidInput_failsWithInvalidInput() = runTest {
        val e = failure { setup().repo.analyze("not a target").toList() }
        assertEquals(ErrorType.INVALID_INPUT, e.type)
    }

    @Test fun offline_failsWithNoInternet() = runTest {
        val s = setup()
        s.network.online = false
        assertEquals(ErrorType.NO_INTERNET, failure { s.repo.analyze("8.8.8.8").toList() }.type)
    }

    @Test fun missingDomain_failsWithDomainNotFound() = runTest {
        val s = setup()
        s.fakes.dnsStatus = 3
        assertEquals(ErrorType.DOMAIN_NOT_FOUND, failure { s.repo.analyze("nope.example").toList() }.type)
        assertTrue(s.store.analyses.first().isEmpty())
    }

    @Test fun rateLimitOnFirstLookup_failsWithRateLimited() = runTest {
        val s = setup()
        s.fakes.dnsHttpCode = 429
        assertEquals(ErrorType.RATE_LIMITED, failure { s.repo.analyze("example.com").toList() }.type)
    }

    @Test fun domainAnalysis_runsAllSevenChecks() = runTest {
        val s = setup()
        val last = s.repo.analyze("example.com").last()
        val ids = last.completed.map { it.id }
        assertEquals(
            listOf(
                CheckId.CERTIFICATE, CheckId.HEADERS, CheckId.AGE, CheckId.EMAIL, CheckId.EXPOSURE,
                CheckId.REPUTATION, CheckId.DNS_SIGNALS,
            ),
            ids,
        )
        assertEquals(CheckState.UNAVAILABLE, last.completed.first { it.id == CheckId.AGE }.state)
    }

    @Test fun dnsSignals_areReadAndNeverChangeTheScore() = runTest {
        val plain = setup()
        val withoutSignals = plain.repo.analyze("example.com").last()
        val s = setup()
        s.fakes.dnssec = true
        s.fakes.ipv6 = true
        s.fakes.caa = true
        val last = s.repo.analyze("example.com").last()
        val signals = last.completed.first { it.id == CheckId.DNS_SIGNALS }
        assertEquals("For experts: DNSSEC on, CAA set, IPv6 yes", signals.summary)
        assertEquals(CheckState.OK, signals.state)
        assertEquals(withoutSignals.score, last.score)
    }

    @Test fun dnsSignalsOff_areAWarningButStillNoScoreChange() = runTest {
        val last = setup().repo.analyze("example.com").last()
        val signals = last.completed.first { it.id == CheckId.DNS_SIGNALS }
        assertEquals("For experts: DNSSEC off, CAA not set, IPv6 no", signals.summary)
        assertEquals(CheckState.WARNING, signals.state)
        assertEquals(0, signals.weight)
    }

    @Test fun mailExtras_areInTheEmailDetail_andNeverChangeTheScore() = runTest {
        val plain = setup()
        val before = plain.repo.analyze("example.com").last()
        val s = setup()
        s.fakes.mtaSts = true
        val last = s.repo.analyze("example.com").last()
        val email = last.completed.first { it.id == CheckId.EMAIL }
        assertTrue(email.detail.contains("MTA-STS: present"))
        assertTrue(email.detail.contains("TLS-RPT: not set."))
        assertEquals(before.score, last.score)
    }

    @Test fun ageIsAskedForTheRegisteredDomain_neverForTheHostingProvider() = runTest {
        for ((typed, asked) in listOf(
            "www.shop.example.com" to "example.com",
            "someone.appspot.com" to "someone.appspot.com",
            "a.b.someone.appspot.com" to "someone.appspot.com",
            "someone.github.io" to null,
            "a.b.someone.github.io" to null,
            "github.io" to "github.io",
        )) {
            val s = setup()
            s.repo.analyze(typed).last()
            // A page on a known free host is not asked about at all.
            assertEquals(typed, listOfNotNull(asked), s.fakes.rdapDomains)
        }
    }

    @Test fun ptDomainWithoutRdap_getsItsAgeFromTheRegistry() = runTest {
        val s = setup()
        s.fakes.ptRegistration = PtRegistration(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 21))
        val last = s.repo.analyze("example.pt").last()
        val age = last.completed.first { it.id == CheckId.AGE }
        assertEquals("Very recent: registered 10 days ago", age.summary)
        assertTrue(age.detail.contains("expires in 10 days"))
    }

    @Test fun otherDomainsNeverReachThePtRegistry() = runTest {
        val s = setup()
        s.repo.analyze("example.com").last()
        assertTrue(s.fakes.ptAsked.isEmpty())
    }

    @Test fun unreachablePtRegistry_leavesOnlyTheAgeUnavailable() = runTest {
        val s = setup()
        s.fakes.ptFails = true
        val last = s.repo.analyze("example.pt").last()
        assertEquals(CheckState.UNAVAILABLE, last.completed.first { it.id == CheckId.AGE }.state)
        assertTrue(last.finished)
    }

    @Test fun withoutAKey_virusTotalIsNeverCalled() = runTest {
        val s = setup(virusTotalKey = "")
        val last = s.repo.analyze("example.com").last()
        assertEquals(0, s.fakes.virusTotalCalls)
        assertEquals(CheckState.UNAVAILABLE, last.completed.first { it.id == CheckId.REPUTATION }.state)
    }

    @Test fun withAKey_reputationCountsInTheScoreAndTheKeyIsSent() = runTest {
        val s = setup(virusTotalKey = "abc123")
        val last = s.repo.analyze("example.com").last()
        assertEquals("abc123", s.fakes.virusTotalKeyUsed)
        assertEquals(CheckState.OK, last.completed.first { it.id == CheckId.REPUTATION }.state)
    }

    @Test fun manyMaliciousDetections_failTheCheckAndCapTheScore() = runTest {
        val s = setup(virusTotalKey = "k")
        s.fakes.virusTotal = {
            Response.success(VirusTotalDomain(VirusTotalData(VirusTotalAttributes(VirusTotalStats(malicious = 7)))))
        }
        val last = s.repo.analyze("example.com").last()
        assertEquals(CheckState.FAIL, last.completed.first { it.id == CheckId.REPUTATION }.state)
        assertTrue(last.score!! <= 40)
    }

    @Test fun aRejectedKey_hasItsOwnReason() = runTest {
        val s = setup(virusTotalKey = "k")
        s.fakes.virusTotal = { Response.error(401, "".toResponseBody()) }
        val reputation = s.repo.analyze("example.com").last().completed.first { it.id == CheckId.REPUTATION }
        assertEquals(CheckState.UNAVAILABLE, reputation.state)
        assertEquals("vt key rejected", reputation.detail)
    }

    @Test fun virusTotalUnknownDomainOrQuota_onlyMakesThatCheckUnavailable() = runTest {
        val s = setup(virusTotalKey = "k")
        s.fakes.virusTotal = { Response.error(404, "".toResponseBody()) }
        assertEquals(CheckState.UNAVAILABLE, s.repo.analyze("example.com").last().completed.first { it.id == CheckId.REPUTATION }.state)
        s.fakes.virusTotal = { Response.error(429, "".toResponseBody()) }
        val last = s.repo.analyze("example.com", force = true).last()
        val reputation = last.completed.first { it.id == CheckId.REPUTATION }
        assertEquals(CheckState.UNAVAILABLE, reputation.state)
        // The quota has its own reason, not the generic "could not be completed".
        assertEquals("vt quota", reputation.detail)
        assertNotNull(last.score)
    }

    @Test fun analysisWhereNothingAnswered_isNotSaved() = runTest {
        val s = setup()
        s.fakes.internetDb = { Response.error(500, "".toResponseBody()) }
        s.fakes.rdapIp = { Response.error(500, "".toResponseBody()) }
        val last = s.repo.analyze("8.8.8.8").last()
        assertTrue(last.completed.all { it.state == CheckState.UNAVAILABLE })
        assertNull(last.score)
        assertTrue(s.store.analyses.first().isEmpty())
        assertNull(last.analysisId)
    }

    @Test fun ioFailureOnOneCheck_onlyMakesThatCheckUnavailable() = runTest {
        val s = setup()
        s.fakes.rdapIp = { throw IOException("boom") }
        val last = s.repo.analyze("8.8.8.8").last()
        assertEquals(CheckState.UNAVAILABLE, last.completed.first { it.id == CheckId.IP_OWNER }.state)
        assertNotEquals(CheckState.UNAVAILABLE, last.completed.first { it.id == CheckId.EXPOSURE }.state)
    }

    @Test fun favorites_toggleAndShowTheLatestScore() = runTest {
        val s = setup()
        assertFalse(s.repo.isFavorite("8.8.8.8").first())
        s.repo.setFavorite("8.8.8.8", true)
        assertTrue(s.repo.isFavorite("8.8.8.8").first())
        assertNull(s.repo.favorites().first().single().score)
        s.repo.analyze("8.8.8.8").last()
        assertNotNull(s.repo.favorites().first().single().score)
        s.repo.setFavorite("8.8.8.8", false)
        assertTrue(s.repo.favorites().first().isEmpty())
    }

    @Test fun setFavorite_refusesAPrivateAddress() = runTest {
        val s = setup()
        try {
            s.repo.setFavorite("192.168.1.1", true)
            fail("a private address cannot be a favorite")
        } catch (e: FarolException) {
            assertEquals(ErrorType.PRIVATE_ADDRESS, e.type)
        }
        assertTrue(s.repo.favorites().first().isEmpty())
    }

    @Test fun recheckFavorites_startsWithTheOldestAnalysis() = runTest {
        val s = setup()
        listOf("8.8.8.8", "1.1.1.1", "9.9.9.9").forEach { s.repo.setFavorite(it, true) }
        s.repo.analyze("1.1.1.1").last()
        s.clock[0] += 60_000
        s.repo.analyze("8.8.8.8").last()
        // never analyzed first, then the older of the two
        assertEquals(listOf("9.9.9.9", "1.1.1.1", "8.8.8.8"), s.repo.recheckFavorites().toList())
    }

    @Test fun recheckFavorites_forcesAFreshAnalysisOfEach() = runTest {
        val s = setup()
        s.repo.setFavorite("8.8.8.8", true)
        s.repo.analyze("8.8.8.8").last()
        val before = s.fakes.internetDbCalls
        assertEquals(listOf("8.8.8.8"), s.repo.recheckFavorites().toList())
        assertEquals(before + 1, s.fakes.internetDbCalls)
    }

    @Test fun history_isNewestFirst() = runTest {
        val s = setup()
        s.repo.analyze("8.8.8.8").last()
        s.clock[0] += 60_000
        s.repo.analyze("1.1.1.1").last()
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), s.repo.history().first().map { it.target })
    }

    @Test fun setFavorite_isIdempotent_soTwoQuickTapsNeverUndoEachOther() = runTest {
        val s = setup()
        s.repo.setFavorite("8.8.8.8", true)
        s.repo.setFavorite("8.8.8.8", true)
        assertTrue(s.repo.isFavorite("8.8.8.8").first())
        s.repo.setFavorite("8.8.8.8", false)
        s.repo.setFavorite("8.8.8.8", false)
        assertFalse(s.repo.isFavorite("8.8.8.8").first())
    }

    @Test fun theHistoryKeepsOnlyTheLastAnalysesOfEachAddress() = runTest {
        val s = setup()
        s.repo.analyze("9.9.9.9", force = true).last()
        repeat(ANALYSES_PER_TARGET + 3) {
            s.clock[0] += 1_000L
            s.repo.analyze("8.8.8.8", force = true).last()
        }
        val kept = s.store.analyses.first().filter { it.target == "8.8.8.8" }.map { it.date }
        assertEquals(ANALYSES_PER_TARGET, kept.size)
        assertEquals("the newest stays", s.clock[0], kept.max())
        assertEquals("another address is left alone", 1, s.store.analyses.first().count { it.target == "9.9.9.9" })
    }

    @Test fun aHistoryThatCannotBeTrimmed_doesNotSpoilTheAnalysis() = runTest {
        val store = object : AnalysisStore by InMemoryAnalysisStore() {
            override suspend fun trim(owner: String?, surplus: (List<AnalysisResult>, List<String>) -> List<Long>) =
                throw FarolException(ErrorType.DATA_UNAVAILABLE)
        }
        assertTrue(setup(store = store).repo.analyze("8.8.8.8", force = true).last().finished)
    }

    /** Different addresses, the older the lower the number. */
    private suspend fun AnalysisStore.fill(count: Int, owner: String? = null) = repeat(count) {
        save(AnalysisResult("site$it.example", TargetType.DOMAIN, emptyList(), 80, date = it + 1L), owner)
    }

    private suspend fun AnalysisStore.targets() = analyses.first().map { it.target }

    @Test fun theHistoryStopsAt500_andForgetsTheOldest() = runTest {
        val s = setup()
        s.store.fill(ANALYSES_IN_HISTORY - 1)
        s.repo.analyze("8.8.8.8").last()
        assertTrue("500 still fit", "site0.example" in s.store.targets())
        s.repo.analyze("9.9.9.9").last()
        assertEquals(ANALYSES_IN_HISTORY, s.store.targets().size)
        assertFalse("site0.example" in s.store.targets())
        assertTrue(s.store.targets().containsAll(listOf("site1.example", "8.8.8.8", "9.9.9.9")))
    }

    @Test fun aHistoryThatIsAlreadyTooLong_isCutTo500AtOnce_andTheFavoriteKeepsItsScore() = runTest {
        val s = setup(store = AccountStore("A"))
        s.store.fill(1_300, owner = "A")
        s.repo.setFavorite("site0.example", true)
        s.repo.analyze("8.8.8.8").last()
        assertEquals(ANALYSES_IN_HISTORY, s.store.targets().size)
        assertEquals(80, s.repo.favorites().first().single().score)
    }

    @Test fun reCheckingAnOldFavorite_stillSaysWhatChanged() = runTest {
        val s = setup()
        s.repo.setFavorite("8.8.8.8", true)
        s.repo.analyze("8.8.8.8").last()
        // Everything saved since then is newer, so the first analysis is now the oldest of all.
        repeat(ANALYSES_IN_HISTORY) {
            s.store.save(AnalysisResult("site$it.example", TargetType.DOMAIN, emptyList(), 80, s.clock[0] + 1 + it), null)
        }
        s.clock[0] += 60 * 60_000L
        s.fakes.internetDb = { Response.success(InternetDbResponse(ports = listOf(443), vulns = listOf("CVE-2020-0001"))) }
        s.repo.recheckFavorites().toList()
        assertEquals(ANALYSES_IN_HISTORY, s.store.targets().size)
        assertTrue(s.repo.favorites().first().single().changed)
    }

    @Test fun theHistoryIsTrimmedForTheAccountThatStartedTheAnalysis() = runTest {
        val store = AccountStore("A")
        store.fill(ANALYSES_IN_HISTORY + 5, owner = "A")
        val s = setup(store = store)
        store.onSaved = { store.current = "B" }
        s.repo.analyze("8.8.8.8").last()
        assertEquals(listOf<String?>("A"), store.trimmedFor)
        assertEquals("B is signed in now", ANALYSES_IN_HISTORY + 6, store.targets().size)
    }

    @Test fun aSiteWasCritical_byItsNewestAnalysis_andNotWhenThereIsNone() = runTest {
        val s = setup()
        s.repo.analyze("8.8.8.8", force = true).last()
        val shown = s.repo.history().first().first { it.target == "8.8.8.8" }.score!!
        assertTrue(s.repo.wasCritical("8.8.8.8", VerdictLevels(100, shown + 1), 1_000))
        assertFalse(s.repo.wasCritical("8.8.8.8", VerdictLevels(100, shown), 1_000))
        assertFalse(s.repo.wasCritical("9.9.9.9", VerdictLevels(100, 100), 1_000))
        val stuck = object : AnalysisStore by InMemoryAnalysisStore() {
            override val analyses: Flow<List<AnalysisResult>> = flow { kotlinx.coroutines.awaitCancellation() }
        }
        assertFalse(setup(store = stuck).repo.wasCritical("8.8.8.8", VerdictLevels(100, 100), 1_000))
    }

    /** Behaves like the Firestore store: it only writes for the account given as owner. */
    private class AccountStore(var current: String?) : AnalysisStore {
        private val inner = InMemoryAnalysisStore()
        val savedFor = mutableListOf<String?>()
        val trimmedFor = mutableListOf<String?>()
        var onSaved: () -> Unit = {}
        override val analyses: Flow<List<AnalysisResult>> get() = inner.analyses
        override val favorites: Flow<List<String>> get() = inner.favorites
        override suspend fun owner(): String? = current
        override suspend fun save(result: AnalysisResult, owner: String?): Long? {
            if (current == null || current != owner) return null
            savedFor += owner
            return inner.save(result, owner).also { onSaved() }
        }
        override suspend fun trim(owner: String?, surplus: (List<AnalysisResult>, List<String>) -> List<Long>) {
            trimmedFor += owner
            if (current == owner) inner.trim(owner, surplus)
        }
        override suspend fun delete(id: Long) = inner.delete(id)
        override suspend fun clear() = inner.clear()
        override suspend fun setFavorite(target: String, favorite: Boolean) = inner.setFavorite(target, favorite)
    }

    @Test fun anAnalysisIsSavedForTheAccountThatStartedIt() = runTest {
        val store = AccountStore(current = "A")
        setup(store = store).repo.analyze("8.8.8.8").last()
        assertEquals(listOf<String?>("A"), store.savedFor)
    }

    @Test fun anAccountChangeDuringAnAnalysis_savesNothing() = runTest {
        val store = AccountStore(current = "A")
        val s = setup(store = store)
        s.fakes.internetDb = {
            store.current = "B"
            Response.success(InternetDbResponse(ports = listOf(443)))
        }
        val last = s.repo.analyze("8.8.8.8").last()
        assertTrue(store.savedFor.isEmpty())
        assertNull(last.analysisId)
    }

    @Test fun recheckFavorites_stopsAsSoonAsTheAccountChanges() = runTest {
        val store = AccountStore(current = "A")
        val s = setup(store = store)
        listOf("8.8.8.8", "1.1.1.1").forEach { s.repo.setFavorite(it, true) }
        s.fakes.internetDb = {
            store.current = "B"
            Response.success(InternetDbResponse(ports = listOf(443)))
        }
        val rechecked = s.repo.recheckFavorites().toList()
        assertTrue(rechecked.size <= 1)
        assertEquals(1, s.fakes.internetDbCalls)
        assertTrue(store.savedFor.isEmpty())
    }

    @Test fun recheckFavorites_waits15sBetweenDomains_whenVirusTotalIsUsed() = runTest {
        val s = setup(virusTotalKey = "k")
        listOf("a.example", "b.example", "c.example").forEach { s.repo.setFavorite(it, true) }
        val start = testScheduler.currentTime
        s.repo.recheckFavorites().toList()
        assertEquals(30_000L, testScheduler.currentTime - start)
    }

    @Test fun recheckFavorites_pausesBrieflyWithoutAKey_andNotForAddresses() = runTest {
        val noKey = setup()
        listOf("a.example", "b.example").forEach { noKey.repo.setFavorite(it, true) }
        val start = testScheduler.currentTime
        noKey.repo.recheckFavorites().toList()
        val withKey = setup(virusTotalKey = "k")
        listOf("8.8.8.8", "a.example", "1.1.1.1").forEach { withKey.repo.setFavorite(it, true) }
        withKey.repo.recheckFavorites().toList()
        assertEquals(FAVORITE_GAP_MS, testScheduler.currentTime - start)
    }

    @Test fun anUnreadableHistory_doesNotStopAnAnalysis() = runTest {
        val broken = object : AnalysisStore by InMemoryAnalysisStore() {
            override val analyses: Flow<List<AnalysisResult>> = flow { throw FarolException(ErrorType.DATA_UNAVAILABLE) }
        }
        assertTrue(setup(store = broken).repo.analyze("8.8.8.8").last().finished)
    }

    @Test fun myNetworkWithoutARecord_isUnavailable_notSafe() = runTest {
        val s = setup()
        s.fakes.internetDb = { Response.error(404, "".toResponseBody()) }
        val network = s.repo.myNetwork()
        assertFalse(network.hasRecord)
        assertEquals(CheckState.UNAVAILABLE, network.exposure.state)
        assertEquals("no exposure data", network.exposure.detail)
    }

    @Test fun myNetworkWithARecord_isEvaluated() = runTest {
        val network = setup().repo.myNetwork()
        assertTrue(network.hasRecord)
        assertEquals(listOf(443), network.ports)
    }

    @Test fun myNetworkWithARecord_keepsHostNamesSoftwareAndNewestCvesFirst() = runTest {
        val s = setup()
        s.fakes.internetDb = {
            Response.success(
                InternetDbResponse(
                    ports = listOf(443, 22), vulns = listOf("CVE-2019-0217", "CVE-2021-44224", "CVE-2021-9999"),
                    hostnames = listOf("a.example"), cpes = listOf("cpe:/a:apache:http_server:2.4.7"),
                ),
            )
        }
        val network = s.repo.myNetwork()
        assertEquals(listOf(22, 443), network.ports)
        assertEquals(listOf("CVE-2021-44224", "CVE-2021-9999", "CVE-2019-0217"), network.cves)
        assertEquals(listOf("a.example"), network.hostnames)
        assertEquals(listOf("apache http server 2.4.7"), network.software)
    }

    @Test fun lookUpAddress_takesADomainOrAnIp_withoutAConnectionType() = runTest {
        val s = setup()
        assertEquals("93.184.216.34", s.repo.lookUpAddress("https://example.com/x").publicIp)
        val ip = s.repo.lookUpAddress("8.8.8.8")
        assertEquals("8.8.8.8", ip.publicIp)
        assertEquals(null, ip.connectionType)
    }

    @Test fun lookUpAddress_refusesPrivateAndInvalidInput_withoutAskingInternetDb() = runTest {
        val s = setup()
        assertEquals(ErrorType.PRIVATE_ADDRESS, failure { s.repo.lookUpAddress("192.168.1.1") }.type)
        assertEquals(ErrorType.INVALID_INPUT, failure { s.repo.lookUpAddress("not an address") }.type)
        assertEquals(0, s.fakes.internetDbCalls)
    }

    @Test fun cveDetails_prefersCvss3_andIgnoresMalformedIds() = runTest {
        val s = setup()
        assertEquals(9.8, s.repo.cveDetails("CVE-2021-41773")?.score)
        assertEquals(null, s.repo.cveDetails("../secret"))
        assertEquals(listOf("CVE-2021-41773"), s.fakes.cveAsked)
        s.fakes.cve = { Response.error(404, "".toResponseBody()) }
        assertEquals(null, s.repo.cveDetails("CVE-2099-99999"))
    }

    @Test fun lookUpAddress_saysWhenADomainHasNoIpv4() = runTest {
        val s = setup()
        s.fakes.noIpv4 = true
        assertEquals("NO_IPV4", failure { s.repo.lookUpAddress("example.com") }.type.name)
    }

    @Test fun lookUpAddress_saysWhenTheDnsLookupFails() = runTest {
        val s = setup()
        s.fakes.dnsStatus = 2 // SERVFAIL, which comes without answers
        s.fakes.noIpv4 = true
        assertEquals("DNS_FAILED", failure { s.repo.lookUpAddress("example.com") }.type.name)
    }

    @Test fun myNetwork_saysWhenTheDatabaseDoesNotAnswer() = runTest {
        val s = setup()
        s.fakes.internetDb = { throw java.net.SocketTimeoutException("slow") }
        assertEquals("SERVICE_UNREACHABLE", failure { s.repo.myNetwork() }.type.name)
        s.fakes.internetDb = { Response.error(503, "".toResponseBody()) }
        assertEquals("SERVICE_UNREACHABLE", failure { s.repo.myNetwork() }.type.name)
    }

    @Test fun cveDetails_saysWhichCvssVersionTheScoreIs() = runTest {
        val s = setup()
        assertTrue("cvssVersion=3" in s.repo.cveDetails("CVE-2021-41773").toString())
        s.fakes.cve = { Response.success(CveDbResponse(cvss = 10.0)) }
        assertTrue("cvssVersion=2" in s.repo.cveDetails("CVE-2009-0796").toString())
    }

    @Test fun cveDetails_readsACveThatOnlyHasCvss4() = runTest {
        val s = setup()
        // The fields CVEDB sends for CVE-2026-133336, read the way Retrofit reads them.
        val json = """{"summary":"A flaw.","cvss":9.5,"cvss_version":4.0,"cvss_v2":null,"cvss_v3":null,"cvss_v4":9.5}"""
        s.fakes.cve = { Response.success(com.google.gson.Gson().fromJson(json, CveDbResponse::class.java)) }
        val details = s.repo.cveDetails("CVE-2026-133336")
        assertEquals(9.5, details?.score)
        assertEquals(4, details?.cvssVersion)
    }

    private fun assertNotEquals(unexpected: Any?, actual: Any?) = assertFalse(unexpected == actual)

    @Test fun aCachedResultIsNotUsedAfterTheScoreSettingsChange() = runTest {
        var settings = ScoreSettings.RECOMMENDED
        val s = setup(scoreSettings = { settings })
        s.repo.analyze("8.8.8.8").last()
        settings = ScoreSettings.TECHNICAL
        assertFalse(s.repo.analyze("8.8.8.8").last().fromCache)
    }

    /** The same data, analyzed with each profile, always says what the recommended settings give. */
    @Test fun withAnyProfile_theScoreFarolWouldGive_isTheOneItGives() = runTest {
        fun data(s: Setup) {
            s.fakes.internetDb = { Response.success(InternetDbResponse(ports = listOf(21, 443), vulns = listOf("CVE-2020-0001"))) }
        }
        val farol = setup().also(::data).repo.analyze("example.com").last().score!!
        listOf(ScoreSettings.TECHNICAL, ScoreSettings.SIMPLE, ScoreSettings.STRICT, ScoreSettings.NO_LIMITS).forEach { profile ->
            val s = setup(scoreSettings = { profile }).also(::data)
            val last = s.repo.analyze("example.com").last()
            assertEquals(farol, ScoreCalculator.reference(last.completed, profile, imitation = false))
            val map = AnalysisMapper.toMap(s.repo.getAnalysis(last.analysisId!!)!!)
            assertEquals(farol, ScoreCalculator.reference(AnalysisMapper.fromMap(1L, map)!!.checks, profile, imitation = false))
        }
    }

    @Test fun recheckFavorites_skipsWhatWasJustAnalyzed() = runTest {
        val s = setup()
        listOf("8.8.8.8", "1.1.1.1").forEach { s.repo.setFavorite(it, true) }
        s.repo.analyze("8.8.8.8").last()
        assertEquals(listOf("1.1.1.1"), s.repo.recheckFavorites(skipAnalyzedSince = s.clock[0]).toList())
    }

    @Test fun changesSince_comparesWithTheLastAnalysisBeforeThatInstant() = runTest {
        val s = setup()
        s.repo.setFavorite("8.8.8.8", true)
        s.repo.analyze("8.8.8.8", force = true).last()
        s.clock[0] += 60_000
        val since = s.clock[0]
        s.fakes.internetDb = { Response.success(InternetDbResponse(ports = listOf(443), vulns = listOf("CVE-2020-0001"))) }
        s.repo.analyze("8.8.8.8", force = true).last()
        s.clock[0] += 60_000
        s.repo.analyze("8.8.8.8", force = true).last() // a later run that sees the same
        assertEquals(listOf("8.8.8.8"), s.repo.changesSince(since).map { it.target })
    }

    @Test fun aLinkShortenerHasNoScore_alsoWhenReadBack() = runTest {
        val s = setup()
        val last = s.repo.analyze("bit.ly").last()
        assertNull(last.score)
        assertEquals("Short link: destination unknown", last.completed.first { it.id == CheckId.REDIRECT }.summary)
        val saved = s.repo.getAnalysis(last.analysisId!!)!!
        assertNull(saved.score)
        assertNull(pt.ismai.farol.domain.ScoreCalculator.calculate(saved.checks))
    }

    @Test fun aPageOnAFreeHostNeverAsksForTheProvidersAge() = runTest {
        val s = setup()
        val age = s.repo.analyze("someone.weebly.com").last().completed.first { it.id == CheckId.AGE }
        assertEquals("Anyone can publish a page here", age.summary)
        assertTrue(s.fakes.rdapDomains.isEmpty())
    }

    @Test fun aDnsErrorPageIsADnsFailure() = runTest {
        val s = setup()
        s.fakes.dnsHttpCode = 503
        assertEquals(ErrorType.DNS_FAILED, failure { s.repo.analyze("example.com").toList() }.type)
    }
}
