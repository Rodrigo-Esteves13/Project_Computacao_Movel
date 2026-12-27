package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.domain.model.Check
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.annotation.StringRes
import pt.ismai.farol.R

private const val DATE_FORMAT = "dd/MM/yyyy HH:mm"

/** Plain text for the Share menu. */
fun reportText(r: AnalysisResult, texts: Texts, levels: VerdictLevels = VerdictLevels.DEFAULT): String {
    val date = SimpleDateFormat(DATE_FORMAT, Locale.forLanguageTag("pt-PT")).format(Date(r.date))
    val type = when (r.type) {
        TargetType.DOMAIN -> texts.get(R.string.report_type_domain)
        TargetType.IP -> texts.get(R.string.report_type_ip)
    }
    val score = r.score?.let { texts.get(R.string.report_score_value, it, ScoreWeights.SCALE) }
        ?: texts.get(R.string.report_no_score)
    val imitation = r.type == TargetType.DOMAIN && Lookalike.detect(r.target) != null
    val settings = ScoreSettings.decode(r.scoreSettings)
    val reference = ScoreCalculator.reference(r.checks, settings, imitation)
    val band = r.score?.let { texts.get(R.string.report_summary_score, texts.get(label(levels.state(it))), it) }
        ?: texts.get(R.string.report_no_score)
    return buildString {
        appendLine(texts.get(R.string.report_header))
        appendLine(texts.get(R.string.report_summary, r.target, band))
        appendLine(texts.get(levels.text(r.score, imitation, reference)))
        appendLine()
        appendLine(texts.get(R.string.report_target, r.target, type))
        appendLine(texts.get(R.string.report_date, date))
        appendLine(texts.get(R.string.report_score, score))
        if (r.type == TargetType.DOMAIN) {
            Lookalike.detect(r.target)?.let {
                appendLine(texts.get(R.string.report_warning, Lookalike.describe(it, texts)))
            }
        }
        if (r.score != null) {
            val coverage = ScoreCalculator.coverage(r.checks, settings)
            if (r.scoreSettings != null) appendLine(texts.get(R.string.report_custom_weights))
            reference?.let { appendLine(texts.get(ReferenceText.of(settings, r.checks), it)) }
            appendLine(texts.plural(R.plurals.report_basis, coverage.total, coverage.available, coverage.total))
            ScoreCalculator.raisedTo(r.checks, settings, imitation)?.let { appendLine(texts.get(R.string.score_raised, it)) }
            ScoreCalculator.cap(r.checks, settings, imitation)?.let {
                appendLine(texts.get(ScoreCapText.of(it), it.limit))
            }
        }
        appendLine()
        r.checks.forEach { appendLine(line(it, texts)) }
        appendLine()
        append(texts.get(R.string.report_notice))
    }
}

private fun line(v: Check, texts: Texts): String =
    texts.get(R.string.report_check_line, v.title, texts.get(label(v.state)), v.summary)

/** The sentence with the score Farol's own settings would give; "%1$d" is that score. */
object ReferenceText {
    /** Only close when [checks] were saved under other rules without what Farol's own would give. */
    @StringRes
    fun of(settings: ScoreSettings?, checks: List<Check>): Int {
        val exact = settings == null || settings.rules.sameEvaluation(ScoreRules.DEFAULT) || checks.any { it.recommended != null }
        return if (exact) R.string.score_reference else R.string.score_reference_about
    }
}

/** The same state names the screens use. */
@StringRes
private fun label(state: CheckState): Int = when (state) {
    CheckState.OK -> R.string.state_ok
    CheckState.WARNING -> R.string.state_warning
    CheckState.FAIL -> R.string.state_fail
    CheckState.UNAVAILABLE -> R.string.state_unavailable
}
