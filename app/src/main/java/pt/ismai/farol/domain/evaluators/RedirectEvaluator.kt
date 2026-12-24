package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * The site sends visitors to [host], outside the registered domain that was typed (or to a private
 * address). Farol does not follow it, so nothing of that other site counts. No points of its own:
 * it only caps the score (see ScoreCalculator).
 */
class RedirectEvaluator(private val texts: Texts) {

    fun evaluate(host: String): Check = Check(
        id = ID,
        title = Checks.title(texts, ID),
        state = CheckState.WARNING,
        summary = texts.get(R.string.redirect_summary, host),
        detail = texts.get(R.string.redirect_detail, host) + "\n\n" + texts.get(R.string.redirect_advice, host),
    )

    /** A link shortener: only its front page was asked, so the destination of the link is unknown. */
    fun shortener(): Check = Check(
        id = ID,
        title = Checks.title(texts, ID),
        state = CheckState.WARNING,
        summary = texts.get(R.string.redirect_shortener_summary),
        detail = texts.get(R.string.redirect_shortener_detail),
        flag = Check.FLAG_SHORTENER,
    )

    private companion object {
        const val ID = CheckId.REDIRECT
    }
}
