package pt.ismai.farol.data.repository

import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pt.ismai.farol.data.remote.AddressGuard
import pt.ismai.farol.domain.ANALYSES_IN_HISTORY
import pt.ismai.farol.domain.ANALYSES_PER_TARGET
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.CveNames
import pt.ismai.farol.domain.FavoriteAlerts
import pt.ismai.farol.domain.KnownHosts
import pt.ismai.farol.domain.ScoreCalculator
import pt.ismai.farol.domain.ScoreRules
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.SoftwareNames
import pt.ismai.farol.domain.TargetNormalizer
import pt.ismai.farol.domain.Texts
import pt.ismai.farol.domain.evaluators.ExposureEvaluator
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.ConnectionType
import pt.ismai.farol.domain.model.CveDetails
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.domain.model.Target
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.util.NetworkStatus

internal const val CACHE_MS = 10 * 60 * 1000L

/** The free VirusTotal quota allows 4 requests per minute: one every 15 s while re-checking favorites. */
internal const val VIRUSTOTAL_GAP_MS = 15_000L

/** Without a key, a short pause still keeps a long list under the limit of rdap.org. */
internal const val FAVORITE_GAP_MS = 1_000L

/** The longest one check may take, whatever its requests add up to. */
internal const val CHECK_LIMIT_MS = 45_000L

/** A unit of work: produces the checks for the given [ids]. */
private class Task(val ids: List<String>, val execute: suspend () -> List<Check>)

internal class AnalysisRepositoryImpl(
    private val checkers: Checkers,
    private val connectivity: NetworkStatus,
    private val texts: DataTexts,
    private val store: AnalysisStore,
    /** The texts of the check results; [texts] holds the "unavailable" reasons. */
    private val domainTexts: Texts,
    private val scoreSettings: suspend () -> ScoreSettings = { ScoreSettings.RECOMMENDED },
    private val now: () -> Long = System::currentTimeMillis,
) : AnalysisRepository {

    override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> = analyzeFor(input, force) { store.owner() }

    /**
     * [owner] is read once, when the analysis starts: the result is only saved for that account,
     * even if another one signs in before the analysis ends.
     */
    private fun analyzeFor(input: String, force: Boolean, owner: suspend () -> String?): Flow<AnalysisProgress> = channelFlow {
        val startedBy = owner()
        val target = TargetNormalizer.parse(input)
            ?: throw FarolException(ErrorType.INVALID_INPUT)
        // A private or reserved address means nothing outside this network: ask nobody about it.
        if (target.type == TargetType.IP && AddressGuard.isBlockedLiteral(target.value)) {
            throw FarolException(ErrorType.PRIVATE_ADDRESS)
        }
        val cached = if (force) null else readCache(target)
        if (cached != null) {
            send(cached)
            return@channelFlow
        }
        if (!connectivity.hasInternet()) throw FarolException(ErrorType.NO_INTERNET)
        // Read once, so the whole analysis uses the same parameters.
        val settings = scoreSettings()
        val tasks = when (target.type) {
            TargetType.DOMAIN -> domainTasks(target.value, settings.rules)
            TargetType.IP -> ipTasks(target.value, settings.rules)
        }
        execute(target, tasks, startedBy, settings.stored())
    }.flowOn(Dispatchers.IO)

    /** A history that cannot be read (listener error) only means there is no cache: analyze. */
    private suspend fun readCache(target: Target): AnalysisProgress? {
        val saved = try {
            store.analyses.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val r = freshResult(saved, target.value, now()) ?: return null
        // Under other rules the score may be different now.
        if (r.rulesVersion != ScoreWeights.RULES_VERSION) return null
        // A cached score computed with other parameters would look like the new ones did nothing.
        if (r.scoreSettings != scoreSettings().stored()) return null
        return AnalysisProgress(
            target = r.target, type = r.type, completed = r.checks, pending = emptyList(),
            score = r.score, finished = true, fromCache = true, analysisId = r.id,
            date = r.date, scoreSettings = r.scoreSettings,
        )
    }

    /** The user's parameters as stored in a result: null while they are the recommended ones. */
    private fun ScoreSettings.stored(): String? = takeIf { it != ScoreSettings.RECOMMENDED }?.encode()

    private suspend fun domainTasks(domain: String, rules: ScoreRules): List<Task> {
        // Resolving first makes a missing domain abort the whole analysis (DOMAIN_NOT_FOUND).
        val resolved = try {
            checkers.resolve(domain)
        } catch (e: FarolException) {
            // With a connection, not reaching dns.google says that the DNS is what fails.
            if (e.type != ErrorType.NO_INTERNET || !connectivity.hasInternet()) throw e
            throw FarolException(ErrorType.DNS_FAILED, e)
        }
        val shortener = KnownHosts.isShortener(domain)
        val checks = listOf(
            Task(listOf(CheckId.CERTIFICATE, CheckId.HEADERS)) {
                val site = checkers.certificateAndHeaders(domain, resolved, rules)
                // Where the front page of a shortener goes is not where its links go.
                if (shortener) site.filterNot { it.id == CheckId.REDIRECT } else site
            },
            Task(listOf(CheckId.AGE)) { listOf(checkers.age(domain, rules)) },
            Task(listOf(CheckId.EMAIL)) { listOf(checkers.email(domain, rules)) },
            Task(listOf(CheckId.EXPOSURE)) { listOf(checkers.exposure(resolved.ipv4, resolved.answered, rules)) },
            Task(listOf(CheckId.REPUTATION)) { listOf(checkers.reputation(domain, rules)) },
            Task(listOf(CheckId.DNS_SIGNALS)) { listOf(checkers.dnsSignals(domain, resolved.dnssec)) },
        )
        return if (shortener) checks + Task(listOf(CheckId.REDIRECT)) { listOf(checkers.shortener()) } else checks
    }

    private fun ipTasks(ip: String, rules: ScoreRules): List<Task> = listOf(
        Task(listOf(CheckId.EXPOSURE)) { listOf(checkers.exposure(ip, rules = rules)) },
        Task(listOf(CheckId.IP_OWNER)) { listOf(checkers.ipOwner(ip)) },
    )

    /** Runs the tasks in parallel, emitting progress on each completion; saves at the end. */
    private suspend fun ProducerScope<AnalysisProgress>.execute(
        target: Target,
        tasks: List<Task>,
        owner: String?,
        parameters: String?,
    ) {
        val order = tasks.flatMap { it.ids }
        val completed = mutableListOf<Check>()
        val pending = order.toMutableList()
        val mutex = Mutex()
        // A check that no task announced (Redirect) goes last.
        fun position(check: Check) = order.indexOf(check.id).let { if (it < 0) order.size else it }
        fun partial(score: Int? = null, finished: Boolean = false, id: Long? = null) = AnalysisProgress(
            target = target.value, type = target.type,
            completed = completed.sortedBy(::position),
            pending = pending.toList(), score = score, finished = finished,
            fromCache = false, analysisId = id, scoreSettings = parameters,
        )
        send(partial())
        coroutineScope {
            tasks.map { task ->
                async {
                    val result = runGuarded(task)
                    mutex.withLock {
                        completed += result
                        pending.removeAll(result.map { it.id }.toSet())
                        send(partial())
                    }
                }
            }.awaitAll()
        }
        val ordered = completed.sortedBy(::position)
        val score = ScoreCalculator.calculate(ordered, ScoreSettings.decode(parameters), imitates(target.value, target.type))
        val result = AnalysisResult(
            target.value, target.type, ordered, score, now(), scoreSettings = parameters,
            rulesVersion = ScoreWeights.RULES_VERSION,
        )
        val id = if (allUnavailable(ordered)) null else store.save(result, owner)
        send(partial(score = score, finished = true, id = id))
        if (id != null) forgetOldest(target.value, id, owner)
    }

    /** Keeps the history from growing forever. Failing only means that the next analysis tries again. */
    private suspend fun forgetOldest(target: String, newest: Long, owner: String?) {
        try {
            store.trim(owner) { analyses, favorites -> surplusOf(analyses, target, newest, favorites) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
    }

    /** FarolException propagates (aborts the analysis); any other failure becomes UNAVAILABLE. */
    private suspend fun runGuarded(task: Task): List<Check> = try {
        withTimeoutOrNull(CHECK_LIMIT_MS) { task.execute() }
            ?: task.ids.map { Checks.unavailable(domainTexts, it, texts.timeout) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: FarolException) {
        throw e
    } catch (e: IOException) {
        if (!connectivity.hasInternet()) throw FarolException(ErrorType.NO_INTERNET, e)
        val reason = if (e is SocketTimeoutException || e.message?.contains("timeout", true) == true) {
            texts.timeout
        } else {
            texts.error
        }
        task.ids.map { Checks.unavailable(domainTexts, it, reason) }
    } catch (e: Exception) {
        task.ids.map { Checks.unavailable(domainTexts, it, texts.error) }
    }

    override suspend fun getAnalysis(id: Long): AnalysisResult? =
        store.analyses.first().firstOrNull { it.id == id }?.let { saved ->
            if (saved.rulesVersion >= ScoreWeights.RULES_VERSION) {
                saved
            } else {
                saved.copy(checks = saved.checks.map { it.copy(rulesVersion = saved.rulesVersion) })
            }
        }

    override fun history(): Flow<List<AnalysisSummary>> = store.analyses.map { list ->
        list.sortedByDescending { it.date }
            .map { AnalysisSummary(it.id, it.target, it.type, it.score, it.date) }
    }

    override suspend fun deleteAnalysis(id: Long) = store.delete(id)

    override suspend fun clearHistory() = store.clear()

    override fun favorites(): Flow<List<FavoriteInfo>> =
        combine(store.favorites, store.analyses) { targets, analyses ->
            targets.map { favoriteInfoFor(it, analyses) }
        }

    override suspend fun changesSince(sinceMs: Long): List<FavoriteInfo> {
        val analyses = store.analyses.first()
        val all = store.favorites.first().map { favoriteInfoFor(it, analyses, sinceMs) }
        return FavoriteAlerts.changedSince(all, sinceMs)
    }

    override fun isFavorite(target: String): Flow<Boolean> {
        val k = key(target)
        return store.favorites.map { k in it }
    }

    /** A private or reserved address could never be re-checked, so it is not accepted. Removing one still works. */
    override suspend fun setFavorite(target: String, favorite: Boolean) {
        val k = key(target)
        if (favorite && AddressGuard.isBlockedLiteral(k)) throw FarolException(ErrorType.PRIVATE_ADDRESS)
        store.setFavorite(k, favorite)
    }

    private fun key(target: String): String = TargetNormalizer.parse(target)?.value ?: target.trim().lowercase()

    /**
     * Oldest analysis first, so a run that was cut short is continued by the next one.
     * The account is read once: the run stops as soon as another one (or nobody) is signed in.
     * With a VirusTotal key, consecutive domains are 15 s apart to stay within its free quota.
     * [skipAnalyzedSince] leaves out the favorites already analyzed at or after that instant.
     */
    override fun recheckFavorites(skipAnalyzedSince: Long?): Flow<String> = flow {
        // The daily job and "Re-check all" take turns: together they would break the VirusTotal quota.
        recheckMutex.withLock { recheckAll(skipAnalyzedSince) }
    }

    private val recheckMutex = Mutex()

    private suspend fun FlowCollector<String>.recheckAll(skipAnalyzedSince: Long?) {
        val owner = store.owner()
        val saved = store.analyses.first()
        val oldestFirst = store.favorites.first().sortedBy { target ->
            saved.filter { it.target == target }.maxOfOrNull { it.date } ?: 0L
        }
        var domainBefore = false
        val due = oldestFirst.filter { target ->
            skipAnalyzedSince == null || saved.none { it.target == target && it.date >= skipAnalyzedSince }
        }
        for (target in due) {
            val isDomain = TargetNormalizer.parse(target)?.type == TargetType.DOMAIN
            if (isDomain && domainBefore) {
                delay(if (checkers.hasVirusTotalKey()) VIRUSTOTAL_GAP_MS else FAVORITE_GAP_MS)
            }
            if (store.owner() != owner) return
            if (isDomain) domainBefore = true
            try {
                analyzeFor(target, force = true) { owner }.collect { }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val serious = e is FarolException &&
                    (e.type == ErrorType.NO_INTERNET || e.type == ErrorType.RATE_LIMITED)
                if (serious) throw e
            }
            emit(target)
        }
    }

    /**
     * Public IP (ipify) + what InternetDB knows about it. Unlike an analysis, a failed lookup aborts
     * the screen. No record of the address (404) says nothing about its ports.
     */
    override suspend fun myNetwork(): NetworkResult = withContext(Dispatchers.IO) {
        if (!connectivity.hasInternet()) throw FarolException(ErrorType.NO_INTERNET)
        publicData(checkers.publicIp(), connectivity.connectionType())
    }

    override suspend fun lookUpAddress(input: String): NetworkResult = withContext(Dispatchers.IO) {
        val target = TargetNormalizer.parse(input) ?: throw FarolException(ErrorType.INVALID_INPUT)
        if (!connectivity.hasInternet()) throw FarolException(ErrorType.NO_INTERNET)
        val ip = when (target.type) {
            TargetType.IP -> target.value
            TargetType.DOMAIN -> ipv4Of(target.value)
        }
        if (AddressGuard.isBlockedLiteral(ip)) throw FarolException(ErrorType.PRIVATE_ADDRESS)
        publicData(ip, connectionType = null)
    }

    /** NXDOMAIN is already DOMAIN_NOT_FOUND; here the name may exist and still give no address. */
    private suspend fun ipv4Of(domain: String): String {
        val resolved = checkers.resolve(domain)
        return resolved.ipv4
            ?: throw FarolException(if (resolved.answered) ErrorType.NO_IPV4 else ErrorType.DNS_FAILED)
    }

    private suspend fun publicData(ip: String, connectionType: ConnectionType?): NetworkResult {
        val answer = try {
            checkers.knownRecord(ip)
        } catch (e: IOException) {
            throw FarolException(ErrorType.SERVICE_UNREACHABLE, e)
        }
        val record = answer
            ?: return NetworkResult(
                ip, connectionType, emptyList(), emptyList(),
                Checks.unavailable(domainTexts, CheckId.EXPOSURE, texts.noExposureData), hasRecord = false,
            )
        val ports = record.ports.orEmpty().distinct().sorted()
        val cves = CveNames.newestFirst(record.vulns.orEmpty())
        return NetworkResult(
            ip, connectionType, ports, cves, ExposureEvaluator(domainTexts, ScoreWeights.EXPECTED_PORTS_HOME).evaluate(ports, cves),
            hostnames = record.hostnames.orEmpty(),
            software = record.cpes.orEmpty().map(SoftwareNames::readable),
        )
    }

    override suspend fun cveDetails(id: String): CveDetails? = withContext(Dispatchers.IO) { checkers.cve(id) }
}

/**
 * The ids of the analyses to delete after [newest], of [target], was saved: those of [target] beyond its
 * [ANALYSES_PER_TARGET] most recent and then the oldest of all beyond [ANALYSES_IN_HISTORY]. Never
 * [newest], even if the clock of the phone went back, nor the latest of a favorite, which gives it its
 * score. The one before it says whether the favorite changed, so it only goes when nothing else can.
 */
internal fun surplusOf(all: List<AnalysisResult>, target: String, newest: Long, favorites: List<String>): List<Long> {
    val newestFirst = all.sortedWith(
        compareByDescending<AnalysisResult> { it.id == newest }.thenByDescending { it.date }.thenByDescending { it.id },
    )
    val ofTarget = newestFirst.filter { it.target == target }.drop(ANALYSES_PER_TARGET).map { it.id }.toSet()
    val left = newestFirst.filterNot { it.id in ofTarget }
    val ofFavorites = left.sortedByDescending { it.date }.groupBy { it.target }.filterKeys(favorites.toSet()::contains).values
    val latest = ofFavorites.map { it.first().id }.toSet() + newest
    val compared = ofFavorites.mapNotNull { it.getOrNull(1)?.id }.toSet()
    val oldest = left.asReversed().filterNot { it.id in latest }.sortedBy { it.id in compared }
        .take((left.size - ANALYSES_IN_HISTORY).coerceAtLeast(0))
    return ofTarget.toList() + oldest.map { it.id }
}

/**
 * Newest saved analysis of [target] if it is at most 10 minutes old and had real data. A date in the
 * future (saved by a device whose clock is ahead) is ignored.
 */
internal fun freshResult(all: List<AnalysisResult>, target: String, nowMs: Long): AnalysisResult? =
    all.filter { it.target == target && it.date <= nowMs }.maxByOrNull { it.date }
        ?.takeIf { nowMs - it.date <= CACHE_MS && !allUnavailable(it.checks) }

/**
 * Last and previous scores come from the saved analyses of the target. The latest one is compared
 * with what each check said the last time it answered, before it or, with [sinceMs], before then.
 */
internal fun favoriteInfoFor(target: String, analyses: List<AnalysisResult>, sinceMs: Long? = null): FavoriteInfo {
    val own = analyses.filter { it.target == target }.sortedByDescending { it.date }
    val last = own.firstOrNull()
    val older = own.drop(1).filter { sinceMs == null || it.date < sinceMs }
        .filter { it.rulesVersion == last?.rulesVersion }
    val baseline = if (last == null) null else baselineOf(older, last)
    return FavoriteInfo(
        target = target,
        score = last?.score,
        previousScore = if (last != null) older.firstOrNull()?.let { comparableScore(it, last) } else null,
        changed = last != null && resultChanged(baseline, last),
        date = last?.date,
        lastAnalysisId = last?.id,
        changedChecks = if (last != null) changedChecks(baseline, last) else emptyList(),
    )
}
