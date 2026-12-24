package pt.ismai.farol.domain

import androidx.annotation.StringRes
import pt.ismai.farol.R

/**
 * The sentence under the score: what the number means for someone about to open the address.
 * Even the best one does not say "safe", because Farol measures signals, not intentions.
 */
object Verdict {
    /** The lowest score shown as "Good" and the lowest shown as "Warning". */
    const val GOOD_FROM = 80
    const val WARNING_FROM = 50

    fun isGood(score: Int?, imitation: Boolean): Boolean = score != null && score >= GOOD_FROM && !imitation

    /** Farol says not to open the address. */
    fun isCritical(score: Int?): Boolean = score != null && score < WARNING_FROM

    /** [imitation]: the name looks like a known one, so the text for a good score is never used. */
    @StringRes
    fun text(score: Int?, imitation: Boolean): Int = when {
        score == null -> R.string.verdict_unknown
        isCritical(score) -> R.string.verdict_critical
        imitation -> R.string.verdict_imitation
        score < GOOD_FROM -> R.string.verdict_warning
        else -> R.string.verdict_good
    }
}
