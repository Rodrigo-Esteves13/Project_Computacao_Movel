package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState

/**
 * The site sends visitors to [host], outside the registered domain that was typed (or to a private
 * address). Farol does not follow it, so nothing of that other site counts. No points of its own:
 * it only caps the score (see ScoreCalculator).
 */
object RedirectEvaluator {
    private const val ID = CheckId.REDIRECT

    fun evaluate(host: String): Check = Check(
        id = ID,
        title = Checks.title(ID),
        state = CheckState.WARNING,
        summary = "Sends visitors to $host",
        detail = "This address redirects to $host, which Farol did not follow. The results describe the " +
            "address you entered, not the destination.\n\nMany sites redirect for good reasons, but fake " +
            "addresses also do it to borrow the look of a real site. Analyze $host separately if you trust it.",
    )
}
