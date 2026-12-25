package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreRules
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/** Weight 20. null = no registration date (UNAVAILABLE). >365 = 20; 90..365 = 12; 30..89 = 6; <30 = 0. */
class AgeEvaluator(private val texts: Texts) {
    /** [daysToExpiry] is informative only: it adds a line to the detail and never changes the points. */
    fun evaluate(daysSinceRegistration: Long?, daysToExpiry: Long? = null, rules: ScoreRules = ScoreRules.DEFAULT): Check {
        val days = daysSinceRegistration
            ?: return Checks.unavailable(texts, ID, texts.get(R.string.age_no_date))
        val summary = texts.get(R.string.age_summary, duration(days))
        val check = evaluateAge(days, summary, rules)
        val expiry = daysToExpiry?.let(::expiryLine) ?: return check
        val explanation = texts.get(R.string.age_explanation)
        return check.copy(detail = check.detail.replace("\n\n$explanation", "\n$expiry\n\n$explanation"))
    }

    /** A page on a free host: the domain's age would be the provider's, so it earns nothing. */
    fun sharedHost(): Check = Check(
        id = ID,
        title = Checks.title(texts, ID),
        state = CheckState.WARNING,
        summary = texts.get(R.string.age_shared_summary),
        detail = texts.get(R.string.age_shared_detail) + "\n\n" + texts.get(R.string.age_explanation),
        points = 0,
        weight = WEIGHT,
        flag = Check.FLAG_SHARED_HOST,
    )

    private fun expiryLine(days: Long): String = when {
        days < 0 -> texts.get(R.string.age_expired, duration(-days))
        days <= EXPIRY_SOON_DAYS -> texts.get(R.string.age_expires_soon, duration(days))
        else -> texts.get(R.string.age_expires_later, duration(days))
    }

    private fun evaluateAge(days: Long, summary: String, rules: ScoreRules): Check {
        val old = rules[ScoreRule.AGE_DAYS_OLD]
        val medium = rules[ScoreRule.AGE_DAYS_MEDIUM]
        val young = rules[ScoreRule.AGE_DAYS_YOUNG]
        // The usual sentences speak of a year and of months: other days need the number itself.
        val usual = old == ScoreRule.AGE_DAYS_OLD.default && medium == ScoreRule.AGE_DAYS_MEDIUM.default &&
            young == ScoreRule.AGE_DAYS_YOUNG.default
        fun detail(@StringRes text: Int, @StringRes own: Int, vararg days: Int) =
            if (usual) texts.get(text) else texts.get(own, *days.toTypedArray())
        return when {
            days > old -> create(
                CheckState.OK, WEIGHT, summary, detail(R.string.age_detail_old, R.string.age_detail_own_old, old),
            )
            days >= medium -> create(
                CheckState.WARNING, rules[ScoreRule.AGE_POINTS_MEDIUM], summary,
                detail(R.string.age_detail_medium, R.string.age_detail_own_medium, medium, old),
            )
            days >= young -> create(
                CheckState.WARNING, rules[ScoreRule.AGE_POINTS_YOUNG], summary,
                detail(R.string.age_detail_young, R.string.age_detail_own_young, medium),
            )
            else -> create(
                CheckState.FAIL, 0, texts.get(R.string.age_summary_recent, duration(days)),
                detail(R.string.age_detail_recent, R.string.age_detail_own_recent, young),
            )
        }
    }

    /** Readable text: days (<30), months (up to 365) or years. */
    private fun duration(days: Long): String {
        val value = days.coerceAtLeast(0)
        return when {
            value > ScoreWeights.DAYS_PER_YEAR -> pluralize(R.plurals.duration_years, value / ScoreWeights.DAYS_PER_YEAR)
            value >= ScoreWeights.DAYS_PER_MONTH -> pluralize(R.plurals.duration_months, value / ScoreWeights.DAYS_PER_MONTH)
            else -> pluralize(R.plurals.duration_days, value)
        }
    }

    private fun pluralize(@PluralsRes id: Int, n: Long): String = texts.plural(id, n.toInt(), n)

    private fun create(state: CheckState, points: Int, summary: String, detail: String) = Check(
        id = ID,
        title = Checks.title(texts, ID),
        state = state,
        summary = summary,
        detail = detail + "\n\n" + texts.get(R.string.age_explanation),
        points = points,
        weight = WEIGHT,
    )

    private companion object {
        const val ID = CheckId.AGE
        const val EXPIRY_SOON_DAYS = 30L
        const val WEIGHT = ScoreWeights.DOMAIN_AGE
    }
}
