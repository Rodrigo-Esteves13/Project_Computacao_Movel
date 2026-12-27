package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.CveDetails
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.domain.model.ThemePref

/** How many analyses of the same address the history keeps; older ones are deleted. */
const val ANALYSES_PER_TARGET = 20

/** How many analyses the history keeps in all; beyond that the oldest are deleted. */
const val ANALYSES_IN_HISTORY = 500

/** Contract between UI and data. Implementation: data/repository/AnalysisRepositoryImpl. */
interface AnalysisRepository {
    /**
     * Validates/normalizes [input]; throws FarolException(INVALID_INPUT) if invalid.
     * Emits [AnalysisProgress] as each check arrives (checks run in parallel).
     * If an analysis of the same target exists that is < 10 min old and [force] == false, emits a single
     * finished progress with fromCache = true. Saves the finished analysis in the DB.
     * Serious errors (no internet, domain not found, 429) -> FarolException in the Flow.
     */
    fun analyze(input: String, force: Boolean = false): Flow<AnalysisProgress>

    suspend fun getAnalysis(id: Long): AnalysisResult?

    fun history(): Flow<List<AnalysisSummary>>
    suspend fun deleteAnalysis(id: Long)
    suspend fun clearHistory()

    fun favorites(): Flow<List<FavoriteInfo>>
    fun isFavorite(target: String): Flow<Boolean>
    suspend fun setFavorite(target: String, favorite: Boolean)

    /**
     * Rechecks SEQUENTIALLY. Emits the target that was just rechecked. Targets analyzed at or after
     * [skipAnalyzedSince] are left alone: a repeated round does not check them twice.
     */
    fun recheckFavorites(skipAnalyzedSince: Long? = null): Flow<String>

    /** Favorites whose latest analysis differs from the last one made before [sinceMs]. */
    suspend fun changesSince(sinceMs: Long): List<FavoriteInfo> = emptyList()

    /** One value each time the server refuses to save something in the account. */
    val saveFailures: Flow<Unit> get() = emptyFlow()

    /** Public IP (ipify) + exposure (InternetDB). */
    suspend fun myNetwork(): NetworkResult

    /** The same public data (InternetDB) about a public IP, or the IPv4 of a domain, typed by the user. */
    suspend fun lookUpAddress(input: String): NetworkResult

    /** Details of one CVE (CVEDB); null if the database does not know it. */
    suspend fun cveDetails(id: String): CveDetails?
}

/**
 * True if the latest saved analysis of [target] was critical, for the user or for Farol itself (see
 * [VerdictLevels.needsConfirmation]); false if there is none or it cannot be read in time.
 */
suspend fun AnalysisRepository.wasCritical(target: String, levels: VerdictLevels, waitMs: Long): Boolean =
    withTimeoutOrNull(waitMs) {
        val last = history().catch { emit(emptyList()) }.first().filter { it.target == target }.maxByOrNull { it.date }
            ?: return@withTimeoutOrNull false
        val reference = getAnalysis(last.id)?.let {
            ScoreCalculator.reference(it.checks, ScoreSettings.decode(it.scoreSettings), Lookalike.detect(it.target) != null)
        }
        levels.needsConfirmation(last.score, reference)
    } ?: false

/** The user's own VirusTotal API key, kept with the account. */
interface ApiKeyRepository {
    /** Empty when there is no key; null while the account's key has not been read yet. */
    val virusTotalKey: Flow<String?>

    /** A blank key removes the saved one. */
    suspend fun setVirusTotalKey(key: String)
}

private const val API_KEY_MAX_LENGTH = 128

/** Keeps ASCII letters and digits only: the key goes into an HTTP header. */
fun cleanApiKey(raw: String): String =
    raw.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.take(API_KEY_MAX_LENGTH)

private val VIRUSTOTAL_KEY = Regex("[0-9a-fA-F]{64}")

/** Whether [raw] has the usual shape of a VirusTotal key. Only worth a warning: the shape may change. */
fun looksLikeVirusTotalKey(raw: String): Boolean = VIRUSTOTAL_KEY.matches(cleanApiKey(raw))

interface SettingsRepository {
    val theme: Flow<ThemePref>
    val timeoutSeconds: Flow<Int>
    /** true if favorites are re-checked once a day in the background. Off by default. */
    val dailyCheck: Flow<Boolean>
    suspend fun setTheme(theme: ThemePref)
    suspend fun setTimeout(seconds: Int)
    suspend fun setDailyCheck(enabled: Boolean)
}

/** The sites whose links open without a question. They follow the account, like the theme. */
interface TrustedSitesRepository {
    /** In alphabetical order. If the list cannot be read, no site is trusted. */
    val trustedSites: Flow<List<TrustedSite>>
    /** Replaces what was said before about the same site. False if the list is full. */
    suspend fun trust(site: TrustedSite): Boolean
    suspend fun stopTrusting(host: String)
    /** Forgets the device's copy only (another account): the account keeps its own. */
    suspend fun forgetTrustedSites()
}

/** The user's own score parameters. They follow the account, like the theme. */
interface ScoreSettingsRepository {
    val scoreSettings: Flow<ScoreSettings>
    /** Invalid settings (weights that do not add up to 100) are ignored. */
    suspend fun setScoreSettings(settings: ScoreSettings)
    /** Forgets the device's copy only (sign-out): the account keeps its own. */
    suspend fun forgetScoreSettings()
}
