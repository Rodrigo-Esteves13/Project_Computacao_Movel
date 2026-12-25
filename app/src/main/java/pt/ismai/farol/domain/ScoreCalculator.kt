package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import kotlin.math.roundToInt

/** Why a score is held down. */
enum class CapReason {
    CERTIFICATE, EXPOSURE, REPUTATION, REDIRECT, RECENT_DOMAIN, YOUNG_DOMAIN, UNKNOWN_AGE, SHARED_HOST, FEW_ENGINES,
    HTTP_DOWNGRADE, IP_ADDRESS, IMITATION,
}

/** The check that held a score down, the highest score allowed because of it, and why. */
data class ScoreCap(val checkId: String, val limit: Int, val reason: CapReason)

/** How much evidence a score rests on: [available] of [total] scored checks produced data. */
data class ScoreCoverage(val available: Int, val total: Int)

/**
 * score = round(sum of points / sum of weights of available checks * 100); null if there are no weights.
 *
 * A domain (an analysis that has a certificate check) only gets a number if the certificate answered
 * and at least [ScoreWeights.MIN_ANSWERED_CHECKS] scored checks answered: silence is not trust.
 *
 * A critical certificate, exposure or reputation result also caps the score, so a site with an invalid
 * certificate cannot look trustworthy just because its other checks are perfect. A redirect to
 * another domain caps it too.
 *
 * A recent domain, a page on a free host, one or two malicious detections, a redirect to plain HTTP, a
 * bare IP address and a name that imitates a known one also cap it: every other signal of such a page
 * is free and in the hands of whoever made it.
 *
 * The other way round, weak settings alone (headers, email, ports, possible flaws) do not make a site
 * critical: on an old domain without any sign of a scam the score stops at [ScoreRule.FLOOR].
 *
 * A link shortener never gets a number: nothing is known about where it leads.
 *
 * The user's own [ScoreSettings] may replace the weights, the caps and every rule, and may switch the
 * caps off; null means the recommendation.
 */
object ScoreCalculator {
    /** [imitation]: the name looks like a known one (see [Lookalike]). */
    fun calculate(checks: List<Check>, settings: ScoreSettings? = null, imitation: Boolean = false): Int? =
        if (hasEnoughData(checks, settings)) cappedScore(checks, settings, imitation) else null

    /**
     * What the score would be with the recommended weights and limits; null when that is what
     * [settings] already are. Each check counts as Farol's own rules see it (see [Check.recommended]).
     */
    fun reference(checks: List<Check>, settings: ScoreSettings?, imitation: Boolean): Int? =
        if (settings == null) null else calculate(checks.map { it.asRecommended() }, null, imitation)

    /**
     * The score of whatever answered, without asking for a minimum. Only for comparing two analyses
     * over the checks they share; never show it to the user.
     */
    fun cappedScore(checks: List<Check>, settings: ScoreSettings? = null, imitation: Boolean = false): Int? {
        val raw = rawScore(checks, settings) ?: return null
        floor(checks, settings, imitation)?.let { if (raw < it) return it }
        return minOf(raw, lowestCap(checks, settings, imitation)?.limit ?: ScoreWeights.SCALE)
    }

    /** The score [checks] were raised to because only the settings of the site are weak, or null. */
    fun raisedTo(checks: List<Check>, settings: ScoreSettings? = null, imitation: Boolean = false): Int? {
        val raw = rawScore(checks, settings) ?: return null
        return floor(checks, settings, imitation)?.takeIf { raw < it }
    }

    /**
     * Null if something may be a scam, or if the domain is not known to be old: such a site can be as
     * low as its checks make it.
     */
    private fun floor(checks: List<Check>, settings: ScoreSettings?, imitation: Boolean): Int? {
        if (imitation || checks.any { it.rulesVersion < ScoreWeights.LIMITS_2_0 }) return null
        if (checks.none { it.id == CheckId.AGE && it.state == CheckState.OK }) return null
        val suspect = checks.any { it.flag == Check.FLAG_SUSPICIOUS } ||
            CAPS.any { rule -> rule.reason !in NOT_SIGNS && checks.any { it.id == rule.id && rule.matches(it) } }
        // A lower limit still wins: the user may have set one for the server's possible flaws.
        val limit = lowestCap(checks, settings, imitation = false)?.limit ?: ScoreWeights.SCALE
        return if (suspect) null else minOf(rulesOf(settings)[ScoreRule.FLOOR], limit)
    }

    private fun hasEnoughData(checks: List<Check>, settings: ScoreSettings?): Boolean {
        if (checks.any { it.flag == Check.FLAG_SHORTENER }) return false
        val certificate = checks.firstOrNull { it.id == CheckId.CERTIFICATE } ?: return true // an IP address
        return certificate.state != CheckState.UNAVAILABLE &&
            coverage(checks).available >= rulesOf(settings)[ScoreRule.MIN_CHECKS]
    }

    private fun rulesOf(settings: ScoreSettings?): ScoreRules = settings?.rules ?: ScoreRules.DEFAULT

    /** The score before any cap; null if no check with a weight answered. */
    private fun rawScore(checks: List<Check>, settings: ScoreSettings?): Int? {
        val counted = checks.filter { it.state != CheckState.UNAVAILABLE && it.weight > 0 }
        // The recommended weights are the exact points of each check; custom ones rescale them.
        val custom = settings?.takeUnless { it.hasRecommendedWeights }
        // A check may earn up to another number of points under the user's rules: that is not its weight.
        fun weightOf(check: Check) = custom?.weight(check.id) ?: BASE_WEIGHTS[check.id] ?: check.weight
        val weights = counted.sumOf(::weightOf)
        if (weights <= 0) return null
        val points = counted.sumOf {
            val earned = it.points.coerceIn(0, it.weight)
            earned.toDouble() * weightOf(it) / it.weight
        }
        return (points / weights * ScoreWeights.SCALE).roundToInt()
    }

    /**
     * The cap that actually lowered the score of [checks], or null. A check whose limit is
     * not below the score changes nothing, so there is nothing to explain to the user.
     */
    fun cap(checks: List<Check>, settings: ScoreSettings? = null, imitation: Boolean = false): ScoreCap? {
        if (checks.any { it.flag == Check.FLAG_SHORTENER }) return null
        val raw = rawScore(checks, settings) ?: return null
        return lowestCap(checks, settings, imitation)?.takeIf { raw > it.limit }
    }

    /**
     * The lowest limit that applies, with the user's own numbers.
     * A result saved before the newer limits existed keeps the score it had, so they do not apply.
     */
    private fun lowestCap(checks: List<Check>, settings: ScoreSettings?, imitation: Boolean): ScoreCap? {
        val rules = rulesOf(settings)
        if (!rules.limitsOn) return null
        val version = checks.minOfOrNull { it.rulesVersion } ?: return null
        val found = CAPS.filter { rule -> version >= rule.since && checks.any { it.id == rule.id && rule.matches(it) } }
            .map { ScoreCap(it.id, limitOf(it, settings), it.reason) }
        val name = ScoreCap(IMITATION_ID, rules.limit(ScoreRule.CAP_IMITATION), CapReason.IMITATION)
            .takeIf { imitation && version >= ScoreWeights.LIMITS_1_2 }
        return (found + listOfNotNull(name)).minByOrNull { it.limit }
    }

    private fun limitOf(rule: CapRule, settings: ScoreSettings?): Int {
        if (rule.rule == null) return settings?.cap(rule.id) ?: rule.limit
        val limit = rulesOf(settings).limit(rule.rule)
        // A few detections are never held tighter than what the user allows for a flagged domain.
        return if (rule.reason == CapReason.FEW_ENGINES) maxOf(limit, settings?.capReputation ?: 0) else limit
    }

    /** Scored checks that answered, out of all scored checks (informative ones are not counted). */
    fun coverage(checks: List<Check>, settings: ScoreSettings? = null): ScoreCoverage {
        // An unavailable check has weight 0, so it is recognised as scored by its id.
        // A check the user weighs at 0% is not part of the score, so it is not counted either.
        val scored = checks.filter {
            (it.weight > 0 || (it.state == CheckState.UNAVAILABLE && it.id in SCORED_IDS)) && settings?.weight(it.id) != 0
        }
        return ScoreCoverage(scored.count { it.state != CheckState.UNAVAILABLE }, scored.size)
    }

    private val SCORED_IDS = setOf(
        CheckId.CERTIFICATE, CheckId.AGE, CheckId.HEADERS, CheckId.EMAIL, CheckId.EXPOSURE,
        CheckId.REPUTATION,
    )

    /** What each check weighs in the recommendation, whatever number of points it can earn. */
    private val BASE_WEIGHTS = mapOf(
        CheckId.HEADERS to ScoreWeights.HEADERS,
        CheckId.EMAIL to ScoreWeights.EMAIL,
    )

    /** The imitation warning is about the name, not about a check. */
    private const val IMITATION_ID = "imitation"

    /**
     * A result of check [id] that [matches] keeps the score at [limit] or below, unless the user set
     * another number: in [rule], or in the four main limits when it is null.
     */
    private class CapRule(
        val id: String,
        val reason: CapReason,
        val limit: Int,
        val rule: ScoreRule? = null,
        /** The rules version that brought this limit. */
        val since: Int = if (rule == null) 0 else ScoreWeights.LIMITS_1_2,
        val matches: (Check) -> Boolean,
    )

    /** An unknown age is not a sign of anything, and possible flaws are about how the server is kept. */
    private val NOT_SIGNS = setOf(CapReason.UNKNOWN_AGE, CapReason.EXPOSURE)

    private val CAPS = listOf(
        CapRule(CheckId.CERTIFICATE, CapReason.CERTIFICATE, ScoreWeights.CAP_CERTIFICATE_FAIL) {
            it.state == CheckState.FAIL
        },
        CapRule(CheckId.EXPOSURE, CapReason.EXPOSURE, ScoreWeights.CAP_EXPOSURE_FAIL) {
            it.state == CheckState.FAIL
        },
        CapRule(CheckId.REPUTATION, CapReason.REPUTATION, ScoreWeights.CAP_REPUTATION_FAIL) {
            it.state == CheckState.FAIL
        },
        CapRule(CheckId.REDIRECT, CapReason.REDIRECT, ScoreWeights.CAP_REDIRECT_ELSEWHERE) {
            it.state == CheckState.WARNING
        },
        CapRule(CheckId.AGE, CapReason.RECENT_DOMAIN, ScoreWeights.CAP_AGE_RECENT, ScoreRule.CAP_RECENT) {
            it.state == CheckState.FAIL
        },
        CapRule(CheckId.AGE, CapReason.YOUNG_DOMAIN, ScoreWeights.CAP_AGE_YOUNG, ScoreRule.CAP_YOUNG, ScoreWeights.LIMITS_2_0) {
            it.state == CheckState.WARNING && it.flag == null
        },
        CapRule(CheckId.AGE, CapReason.UNKNOWN_AGE, ScoreWeights.CAP_AGE_UNKNOWN, ScoreRule.CAP_AGE_UNKNOWN, ScoreWeights.LIMITS_2_0) {
            it.state == CheckState.UNAVAILABLE
        },
        // Only the analysis of an IP address has this check.
        CapRule(CheckId.IP_OWNER, CapReason.IP_ADDRESS, ScoreWeights.CAP_IP, ScoreRule.CAP_IP, ScoreWeights.LIMITS_2_0) { true },
        CapRule(CheckId.AGE, CapReason.SHARED_HOST, ScoreWeights.CAP_SHARED_HOST, ScoreRule.CAP_SHARED_HOST) {
            it.flag == Check.FLAG_SHARED_HOST
        },
        // Results saved before 2.0 have no flag, but only these detections were worth that many points.
        CapRule(CheckId.REPUTATION, CapReason.FEW_ENGINES, ScoreWeights.CAP_FEW_MALICIOUS, ScoreRule.CAP_FEW_ENGINES) {
            it.flag == Check.FLAG_FEW_ENGINES || it.state == CheckState.WARNING && it.flag == null &&
                it.points == ScoreWeights.REPUTATION_POINTS_FEW_MALICIOUS
        },
        CapRule(CheckId.CERTIFICATE, CapReason.HTTP_DOWNGRADE, ScoreWeights.CAP_HTTP_DOWNGRADE, ScoreRule.CAP_HTTP) {
            it.flag == Check.FLAG_HTTP_DOWNGRADE
        },
    )
}
