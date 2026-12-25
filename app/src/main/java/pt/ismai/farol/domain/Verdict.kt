package pt.ismai.farol.domain

import androidx.annotation.StringRes
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.CheckState

/** The recommended levels. The user may set others (see [VerdictLevels]). */
object Verdict {
    /** The lowest score shown as "Good" and the lowest shown as "Warning". */
    const val GOOD_FROM = 80
    const val WARNING_FROM = 50
}

/**
 * From which score an address reads as "Good" and as "Warning"; below that it is "Critical".
 *
 * Several functions take a `reference`: the score with the recommended weights, limits and levels.
 * Whatever the user changed, a result that Farol itself would not call good never reads as "no
 * warning signs", and one it would call critical still asks before a browser opens.
 */
data class VerdictLevels(val goodFrom: Int = Verdict.GOOD_FROM, val warningFrom: Int = Verdict.WARNING_FROM) {
    fun state(score: Int): CheckState = when {
        score >= goodFrom -> CheckState.OK
        score >= warningFrom -> CheckState.WARNING
        else -> CheckState.FAIL
    }

    /** Good for the user and, whatever level they set, also for Farol. */
    fun isGood(score: Int?, imitation: Boolean, reference: Int? = score): Boolean =
        score != null && score >= goodFrom && (reference ?: score) >= Verdict.GOOD_FROM && !imitation

    /** Farol says not to open the address. */
    fun isCritical(score: Int?): Boolean = score != null && score < warningFrom

    /** The browsers stay hidden until the user confirms. */
    fun needsConfirmation(score: Int?, reference: Int? = score): Boolean =
        isCritical(score) || (reference != null && reference < Verdict.WARNING_FROM)

    /**
     * The sentence under the score: what the number means for someone about to open the address.
     * Even the best one does not say "safe", because Farol measures signals, not intentions.
     * [imitation]: the name looks like a known one, so the text for a good score is never used.
     */
    @StringRes
    fun text(score: Int?, imitation: Boolean, reference: Int? = score): Int = when {
        score == null -> R.string.verdict_unknown
        isCritical(score) -> R.string.verdict_critical
        imitation -> R.string.verdict_imitation
        isGood(score, imitation = false, reference) -> R.string.verdict_good
        else -> R.string.verdict_warning
    }

    companion object {
        val DEFAULT = VerdictLevels()
    }
}
