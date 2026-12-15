package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import kotlin.math.roundToInt

/** Why a score was held down: the check that failed and the highest score allowed because of it. */
data class ScoreCap(val checkId: String, val limit: Int)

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
 * The user's own [ScoreSettings] may replace the weights and the caps; null means the recommendation.
 */
object ScoreCalculator {
    fun calculate(checks: List<Check>, settings: ScoreSettings? = null): Int? =
        if (hasEnoughData(checks)) cappedScore(checks, settings) else null

    /**
     * The score of whatever answered, without asking for a minimum. Only for comparing two analyses
     * over the checks they share; never show it to the user.
     */
    fun cappedScore(checks: List<Check>, settings: ScoreSettings? = null): Int? {
        val raw = rawScore(checks, settings) ?: return null
        return minOf(raw, lowestCap(checks, settings)?.limit ?: ScoreWeights.SCALE)
    }

    private fun hasEnoughData(checks: List<Check>): Boolean {
        val certificate = checks.firstOrNull { it.id == CheckId.CERTIFICATE } ?: return true // an IP address
        return certificate.state != CheckState.UNAVAILABLE &&
            coverage(checks).available >= ScoreWeights.MIN_ANSWERED_CHECKS
    }

    /** The score before any cap; null if no check with a weight answered. */
    private fun rawScore(checks: List<Check>, settings: ScoreSettings?): Int? {
        val counted = checks.filter { it.state != CheckState.UNAVAILABLE && it.weight > 0 }
        // The recommended weights are the exact points of each check; custom ones rescale them.
        val custom = settings?.takeUnless { it.hasRecommendedWeights }
        val weights = counted.sumOf { custom?.weight(it.id) ?: it.weight }
        if (weights <= 0) return null
        val points = counted.sumOf {
            val earned = it.points.coerceIn(0, it.weight)
            val weight = custom?.weight(it.id) ?: it.weight
            earned.toDouble() * weight / it.weight
        }
        return (points / weights * ScoreWeights.SCALE).roundToInt()
    }

    /**
     * The cap that actually lowered the score of [checks], or null. A check whose limit is
     * not below the score changes nothing, so there is nothing to explain to the user.
     */
    fun cap(checks: List<Check>, settings: ScoreSettings? = null): ScoreCap? {
        val raw = rawScore(checks, settings) ?: return null
        return lowestCap(checks, settings)?.takeIf { raw > it.limit }
    }

    /** The lowest limit among the results that can cap a score. */
    private fun lowestCap(checks: List<Check>, settings: ScoreSettings?): ScoreCap? = CAPS
        .filter { rule -> checks.any { it.id == rule.id && it.state == rule.state } }
        .map { ScoreCap(it.id, settings?.cap(it.id) ?: it.limit) }
        .minByOrNull { it.limit }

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

    /** A result of check [id] in [state] keeps the score at [limit] or below. */
    private class CapRule(val id: String, val state: CheckState, val limit: Int)

    private val CAPS = listOf(
        CapRule(CheckId.CERTIFICATE, CheckState.FAIL, ScoreWeights.CAP_CERTIFICATE_FAIL),
        CapRule(CheckId.EXPOSURE, CheckState.FAIL, ScoreWeights.CAP_EXPOSURE_FAIL),
        CapRule(CheckId.REPUTATION, CheckState.FAIL, ScoreWeights.CAP_REPUTATION_FAIL),
        CapRule(CheckId.REDIRECT, CheckState.WARNING, ScoreWeights.CAP_REDIRECT_ELSEWHERE),
    )
}
