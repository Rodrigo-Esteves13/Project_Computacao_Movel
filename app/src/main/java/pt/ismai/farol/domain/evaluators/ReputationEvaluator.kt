package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * Weight 15. From the counts of the VirusTotal security engines: no detections = 15 OK;
 * only "suspicious" = 8 WARNING; 1 or 2 "malicious" = 3 WARNING; more than 2 = 0 FAIL.
 * One or two engines can be a false alarm, so only a larger number is critical.
 */
class ReputationEvaluator(private val texts: Texts) {
    fun evaluate(malicious: Int, suspicious: Int): Check = when {
        malicious > ScoreWeights.REPUTATION_MANY_MALICIOUS -> create(
            CheckState.FAIL, 0, engines(R.plurals.reputation_flagged, malicious),
            R.string.reputation_many_detail,
        )
        malicious > 0 -> create(
            CheckState.WARNING, ScoreWeights.REPUTATION_POINTS_FEW_MALICIOUS,
            engines(R.plurals.reputation_flagged, malicious),
            R.string.reputation_few_detail,
        )
        suspicious > 0 -> create(
            CheckState.WARNING, ScoreWeights.REPUTATION_POINTS_SUSPICIOUS,
            engines(R.plurals.reputation_suspicious, suspicious),
            R.string.reputation_suspicious_detail,
        )
        else -> create(
            CheckState.OK, WEIGHT, texts.get(R.string.reputation_clean_summary), R.string.reputation_clean_detail,
        )
    }

    private fun engines(@PluralsRes id: Int, n: Int): String = texts.plural(id, n, n)

    private fun create(state: CheckState, points: Int, summary: String, @StringRes detail: Int) = Check(
        id = ID,
        title = Checks.title(texts, ID),
        state = state,
        summary = summary,
        detail = texts.get(detail) + "\n\n" + texts.get(R.string.reputation_explanation),
        points = points,
        weight = WEIGHT,
    )

    private companion object {
        const val ID = CheckId.REPUTATION
        const val WEIGHT = ScoreWeights.REPUTATION
    }
}
