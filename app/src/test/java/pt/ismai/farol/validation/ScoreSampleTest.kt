package pt.ismai.farol.validation

import java.io.File
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import pt.ismai.farol.TestTexts
import pt.ismai.farol.R
import pt.ismai.farol.data.remote.ConfigurableTimeout
import pt.ismai.farol.data.remote.CveDbApi
import pt.ismai.farol.data.remote.DnsApi
import pt.ismai.farol.data.remote.HttpChecker
import pt.ismai.farol.data.remote.InternetDbApi
import pt.ismai.farol.data.remote.IpifyApi
import pt.ismai.farol.data.remote.PtWhoisClient
import pt.ismai.farol.data.remote.RdapApi
import pt.ismai.farol.data.remote.VirusTotalApi
import pt.ismai.farol.data.remote.createApi
import pt.ismai.farol.data.remote.createOkHttp
import pt.ismai.farol.data.repository.AnalysisRepositoryImpl
import pt.ismai.farol.data.repository.Checkers
import pt.ismai.farol.data.repository.DataTexts
import pt.ismai.farol.data.repository.InMemoryAnalysisStore
import pt.ismai.farol.domain.KnownHosts
import pt.ismai.farol.domain.Lookalike
import pt.ismai.farol.domain.ScoreCalculator
import pt.ismai.farol.domain.VerdictLevels
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.ConnectionType
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.util.NetworkStatus

/** One analyzed domain of the sample. [error] is set when the whole analysis failed. */
internal data class Outcome(
    val group: String,
    val domain: String,
    val score: Int? = null,
    val imitation: Boolean = false,
    val cap: String? = null,
    val checks: List<Check> = emptyList(),
    val error: String? = null,
) {
    /** What the app would show, with the recommended levels. */
    val verdict: String = when {
        score == null -> "none"
        VerdictLevels.DEFAULT.isCritical(score) -> "critical"
        VerdictLevels.DEFAULT.isGood(score, imitation) -> "good"
        else -> "warning"
    }
}

/**
 * The chance that a random honest site scores above a random phishing one: 0.5 is a coin, 1 is perfect.
 * A tie counts as half. Null if either side is empty.
 */
internal fun separation(honest: List<Int>, phishing: List<Int>): Double? {
    if (honest.isEmpty() || phishing.isEmpty()) return null
    val wins = honest.sumOf { h -> phishing.sumOf { p -> if (h > p) 1.0 else if (h == p) 0.5 else 0.0 } }
    return wins / (honest.size * phishing.size)
}

/**
 * Measures the score on a labelled sample of real domains, with the app's own network code and rules.
 * It needs the internet and its answer changes with the sites, so it only runs when FAROL_SAMPLE names
 * a file with one "group,domain" per line, where the group "phishing" holds the dangerous ones (see
 * README). Without a VirusTotal key, like a guest. The results go to "<sample>-results.csv" and
 * "<sample>-summary.txt".
 */
class ScoreSampleTest {
    @Test fun separation_goesFromACoinToPerfect() {
        assertEquals(1.0, separation(listOf(80, 90), listOf(10, 20))!!, 0.0)
        assertEquals(0.0, separation(listOf(10), listOf(20))!!, 0.0)
        assertEquals(0.5, separation(listOf(60, 60), listOf(60))!!, 0.0)
        assertNull(separation(emptyList(), listOf(1)))
    }

    @Test fun measureTheSample() {
        val path = System.getenv("FAROL_SAMPLE").orEmpty()
        assumeTrue("FAROL_SAMPLE is not set", path.isNotBlank())
        val file = File(path)
        val sample = file.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.substringBefore(',') to it.substringAfter(',') }
        val outcomes = runBlocking { sample.map { (group, domain) -> async { analyze(group, domain) } }.awaitAll() }
        val base = file.path.removeSuffix(".csv")
        File("$base-results.csv").writeText(csv(outcomes))
        File("$base-summary.txt").writeText(summary(outcomes))
    }

    private val timeout = ConfigurableTimeout()
    private val client = createOkHttp(timeout)
    private val checkers = Checkers(
        dns = createApi<DnsApi>(client, DnsApi.BASE_URL),
        internetDb = createApi<InternetDbApi>(client, InternetDbApi.BASE_URL),
        ipify = createApi<IpifyApi>(client, IpifyApi.BASE_URL),
        rdap = createApi<RdapApi>(client, RdapApi.BASE_URL),
        http = HttpChecker(client),
        virusTotal = createApi<VirusTotalApi>(client, VirusTotalApi.BASE_URL),
        virusTotalKey = { "" },
        texts = Reasons,
        ptWhois = PtWhoisClient(timeoutSeconds = { timeout.seconds }),
        domainTexts = TestTexts,
        cveDb = createApi<CveDbApi>(client, CveDbApi.BASE_URL),
    )
    private val turn = Mutex()

    /** Again when a source refused for asking too often: that would measure this test, not the site. */
    private suspend fun analyze(group: String, domain: String): Outcome {
        var outcome = analyzeOnce(group, domain)
        repeat(RETRIES) {
            if (outcome.checks.none { Reasons.rateLimited in it.detail }) return outcome
            delay(RETRY_MS)
            outcome = analyzeOnce(group, domain)
        }
        return outcome
    }

    private suspend fun analyzeOnce(group: String, domain: String): Outcome {
        // rdap.org allows 10 requests in 10 seconds; the pages of free hosts are not asked about.
        if (!KnownHosts.isFreeHost(domain)) turn.withLock { delay(GAP_MS) }
        val repository = AnalysisRepositoryImpl(checkers, Online, Reasons, InMemoryAnalysisStore(), TestTexts)
        return try {
            val result = repository.analyze(domain).last()
            val imitation = Lookalike.detect(result.target) != null
            Outcome(
                group, result.target, result.score, imitation,
                ScoreCalculator.cap(result.completed, imitation = imitation)?.reason?.name, result.completed,
            )
        } catch (e: FarolException) {
            Outcome(group, domain, error = e.type.name)
        }
    }

    private fun csv(outcomes: List<Outcome>): String = buildString {
        appendLine("group;domain;score;verdict;imitation;limit;error;checks")
        outcomes.forEach { o ->
            val checks = o.checks.joinToString(" | ") { c ->
                "${c.id}=${c.state}" + if (c.weight > 0) " ${c.points}/${c.weight}" else " (${c.summary} ${c.detail.lines().first()})"
            }.replace(';', ',')
            appendLine(listOf(o.group, o.domain, o.score ?: "", o.verdict, o.imitation, o.cap ?: "", o.error ?: "", checks).joinToString(";"))
        }
    }

    private fun summary(outcomes: List<Outcome>): String = buildString {
        outcomes.groupBy { it.group }.forEach { (group, all) ->
            val scores = all.mapNotNull { it.score }.sorted()
            val verdicts = listOf("good", "warning", "critical", "none")
                .joinToString { v -> "$v ${all.count { it.verdict == v }}" }
            appendLine("$group: ${all.size} domains; $verdicts")
            if (scores.isNotEmpty()) appendLine("  score: lowest ${scores.first()}, median ${scores[scores.size / 2]}, highest ${scores.last()}")
            appendLine("  limits: ${all.mapNotNull { it.cap }.groupingBy { it }.eachCount()}")
            appendLine("  errors: ${all.mapNotNull { it.error }.groupingBy { it }.eachCount()}")
            val silent = all.flatMap { it.checks }.filter { it.state == CheckState.UNAVAILABLE }
            appendLine("  without an answer: ${silent.groupingBy { it.id }.eachCount()}")
            appendLine("  refused for asking too often: ${silent.count { Reasons.rateLimited in it.detail }}")
        }
        val (phishing, honest) = outcomes.partition { it.group == PHISHING }
        val value = separation(honest.mapNotNull { it.score }, phishing.mapNotNull { it.score })
        appendLine("separation: ${value?.let { String.format(Locale.ROOT, "%.3f", it) } ?: "unknown"}")
    }

    private object Online : NetworkStatus {
        override fun hasInternet() = true
        override fun connectionType() = ConnectionType.OTHER
    }

    private object Reasons : DataTexts {
        override val timeout get() = TestTexts.get(R.string.data_reason_timeout)
        override val error get() = TestTexts.get(R.string.data_reason_error)
        override val noRdap get() = TestTexts.get(R.string.data_reason_no_rdap)
        override val noIp get() = TestTexts.get(R.string.data_reason_no_ip)
        override val blockedAddress get() = TestTexts.get(R.string.data_reason_blocked_address)
        override val noHeaders get() = TestTexts.get(R.string.data_reason_no_headers)
        override fun redirected(host: String) = TestTexts.get(R.string.data_redirected, host)
        override val noDns get() = TestTexts.get(R.string.data_reason_no_dns)
        override fun mxWith(servers: String) = TestTexts.get(R.string.data_mx_with, servers)
        override val mxNone get() = TestTexts.get(R.string.data_mx_none)
        override val noReputationKey get() = TestTexts.get(R.string.data_reason_no_reputation_key)
        override val unknownToVirusTotal get() = TestTexts.get(R.string.data_reason_unknown_to_virustotal)
        override val noExposureData get() = TestTexts.get(R.string.data_reason_no_exposure_data)
        override val virusTotalQuota get() = TestTexts.get(R.string.data_reason_virustotal_quota)
        override val virusTotalKeyRejected get() = TestTexts.get(R.string.data_reason_virustotal_key_rejected)
        override val rateLimited get() = TestTexts.get(R.string.data_reason_rate_limited)
        override val registryDown get() = TestTexts.get(R.string.data_reason_rdap_down)
        override val siteRefused get() = TestTexts.get(R.string.data_reason_site_refused)
        override val localDnsBlocked get() = TestTexts.get(R.string.data_reason_local_dns)
        override val noAddress get() = TestTexts.get(R.string.data_reason_no_address)
        override val oldTls get() = TestTexts.get(R.string.data_reason_old_tls)
    }

    private companion object {
        const val PHISHING = "phishing"
        const val GAP_MS = 1_400L
        const val RETRY_MS = 15_000L
        const val RETRIES = 3
    }
}
