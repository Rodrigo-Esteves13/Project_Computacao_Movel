package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/** Informative: weight 0, never changes the score. OK if a name exists, otherwise UNAVAILABLE. */
class IpOwnerEvaluator(private val texts: Texts) {
    fun evaluate(name: String?, country: String?): Check {
        if (name.isNullOrBlank()) {
            return Checks.unavailable(texts, ID, texts.get(R.string.ip_owner_unknown))
        }
        val owner = name.trim()
        val summary = if (country.isNullOrBlank()) owner else "$owner (${country.trim()})"
        val location = if (country.isNullOrBlank()) "" else " " + texts.get(R.string.ip_owner_country, country.trim())
        return Check(
            id = ID,
            title = Checks.title(texts, ID),
            state = CheckState.OK,
            summary = summary,
            detail = texts.get(R.string.ip_owner_managed_by, owner) + location + "\n\n" +
                texts.get(R.string.ip_owner_explanation),
            points = 0,
            weight = ScoreWeights.IP_OWNER,
        )
    }

    private companion object {
        const val ID = CheckId.IP_OWNER
    }
}
