package pt.ismai.farol.domain.model

import pt.ismai.farol.domain.ScoreWeights

/** State of a check. It is never conveyed by color alone: see StateIcon. */
enum class CheckState { OK, WARNING, FAIL, UNAVAILABLE }

enum class TargetType { DOMAIN, IP }

/** Stable check ids (used in routes and in the JSON stored in the DB). */
object CheckId {
    const val CERTIFICATE = "certificate"
    const val AGE = "age"
    const val HEADERS = "headers"
    const val EMAIL = "email"
    const val EXPOSURE = "exposure"
    const val IP_OWNER = "ip_owner"
    const val REPUTATION = "reputation"
    const val DNS_SIGNALS = "dns_signals"
    /** Only present when the site sends visitors to another domain. */
    const val REDIRECT = "redirect"
}

/**
 * Result of a check.
 * [points] and [weight]: points earned and maximum weight (see ScoreCalculator).
 * If [state] == UNAVAILABLE the check does not count toward the score.
 */
data class Check(
    val id: String,
    val title: String,
    val state: CheckState,
    val summary: String,
    val detail: String,
    val points: Int = 0,
    val weight: Int = 0,
    /** Something the score rules and the favorite alerts need that the state does not say. */
    val flag: String? = null,
    /** Lower when a result saved under older rules is read back: the newer score limits do not apply. */
    val rulesVersion: Int = ScoreWeights.RULES_VERSION,
    /** What Farol's own rules give for the same data; only set when the user changed the rules. */
    val recommended: Judged? = null,
) {
    data class Judged(val state: CheckState, val points: Int, val weight: Int, val flag: String?)

    /** This check as Farol's own rules see it. */
    fun asRecommended(): Check =
        recommended?.let { copy(state = it.state, points = it.points, weight = it.weight, flag = it.flag, recommended = null) } ?: this

    companion object {
        const val FLAG_HTTP_DOWNGRADE = "http_downgrade"
        const val FLAG_SHARED_HOST = "shared_host"
        const val FLAG_SHORTENER = "shortener"
        const val FLAG_FEW_ENGINES = "few_engines"
        const val FLAG_SUSPICIOUS = "suspicious"
    }
}

/** Target already validated and normalized (see TargetNormalizer). */
data class Target(val value: String, val type: TargetType)

/** Complete analysis. [id] = 0 if not yet saved in the DB. */
data class AnalysisResult(
    val target: String,
    val type: TargetType,
    val checks: List<Check>,
    val score: Int?,
    val date: Long,
    val id: Long = 0,
    /** The user's score parameters when this was computed (see ScoreSettings); null = recommended. */
    val scoreSettings: String? = null,
    /** [pt.ismai.farol.domain.ScoreWeights.RULES_VERSION] when this was computed; 0 before 1.2. */
    val rulesVersion: Int = 0,
)

/** Emitted several times during an analysis (progressive UI). */
data class AnalysisProgress(
    val target: String,
    val type: TargetType,
    val completed: List<Check>,
    /** ids of the checks still running (spinner) */
    val pending: List<String>,
    /** only filled when [finished] */
    val score: Int?,
    val finished: Boolean,
    val fromCache: Boolean,
    /** id in the DB, only when [finished] */
    val analysisId: Long?,
    /** When the data was collected, only for a saved or cached analysis (null for a fresh one). */
    val date: Long? = null,
    /** As in [AnalysisResult.scoreSettings]. */
    val scoreSettings: String? = null,
)

/** History row. */
data class AnalysisSummary(
    val id: Long,
    val target: String,
    val type: TargetType,
    val score: Int?,
    val date: Long,
)

data class FavoriteInfo(
    val target: String,
    val score: Int?,
    val previousScore: Int?,
    /** true if the last recheck changed the score or the state of any check */
    val changed: Boolean,
    val date: Long?,
    val lastAnalysisId: Long?,
    /** titles of the checks whose state differs from the previous analysis */
    val changedChecks: List<String> = emptyList(),
)

/** How the device is connected; the screen turns it into text. */
enum class ConnectionType { WIFI, MOBILE, ETHERNET, OTHER, NONE }

data class NetworkResult(
    /** The address that was looked up: the device's public IP or the one the user asked about. */
    val publicIp: String,
    /** null when the address is not the device's own. */
    val connectionType: ConnectionType?,
    val ports: List<Int>,
    val cves: List<String>,
    val exposure: Check,
    val hasRecord: Boolean = true,
    val hostnames: List<String> = emptyList(),
    /** Software InternetDB saw on the address, for example "openbsd openssh 6.6.1p1". */
    val software: List<String> = emptyList(),
)

/**
 * What the CVE database says about one vulnerability. [score] is the CVSS score, 0 to 10, on the
 * scale of [cvssVersion] (2, 3 or 4).
 */
data class CveDetails(val id: String, val summary: String, val score: Double?, val cvssVersion: Int = 3)

enum class ErrorType { NO_INTERNET, DOMAIN_NOT_FOUND, RATE_LIMITED, INVALID_INPUT, PRIVATE_ADDRESS, DATA_UNAVAILABLE, NO_IPV4, DNS_FAILED, SERVICE_UNREACHABLE, UNKNOWN }

/** The repositories throw this; the ViewModel catches it and maps it to an error string. */
class FarolException(val type: ErrorType, cause: Throwable? = null) : Exception(type.name, cause)

enum class ThemePref { SYSTEM, DARK, LIGHT }
