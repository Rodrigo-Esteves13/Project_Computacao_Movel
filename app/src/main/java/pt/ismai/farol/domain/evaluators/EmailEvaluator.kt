package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreRules
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import java.util.Locale
import androidx.annotation.StringRes
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * Weight 20. spf/dmarc = already-cleaned TXT record text, or null if absent.
 * SPF (v=spf1) 8 (4 if it is neutral: it ends in ?all, or has no "all" and no "redirect="; 0 if it ends
 * in +all because anyone may send), DMARC (v=DMARC1) 6, DMARC with p=quarantine or p=reject 6 (3 if pct
 * is below 100). A domain without mail servers and without SPF gets at least 10. A domain with more
 * than one SPF or DMARC record gets nothing for that record.
 */
class EmailEvaluator(private val texts: Texts) {
    /**
     * [dmarcInherited]: the DMARC record belongs to a parent domain, so its "sp=" policy applies if present.
     * [noMail]: the domain has no mail servers, so a missing SPF is less serious.
     * [spfDuplicated] and [dmarcDuplicated]: the domain publishes more than one such record.
     */
    fun evaluate(
        spf: String?,
        dmarc: String?,
        dmarcInherited: Boolean = false,
        spfDuplicated: Boolean = false,
        dmarcDuplicated: Boolean = false,
        noMail: Boolean = false,
        rules: ScoreRules = ScoreRules.DEFAULT,
    ): Check {
        val weight = rules.emailPoints
        val hasSpf = !spfDuplicated && beginsWith(spf, "v=spf1")
        val qualifier = allQualifier(spf.orEmpty())
        val noRule = qualifier == null && !hasRedirect(spf.orEmpty())
        val spfPoints = if (hasSpf) spfPoints(qualifier, noRule, rules) else 0
        val policy = tags(dmarc.orEmpty())
        val hasDmarc = !dmarcDuplicated && policy["v"] == "dmarc1"
        val inherited = if (dmarcInherited) policy["sp"] else null
        val pct = policy["pct"]?.toIntOrNull() ?: ScoreWeights.DMARC_FULL_PCT
        // "t=y" (test mode) and "pct=0" ask receivers not to apply the policy.
        val strong = hasDmarc && (inherited ?: policy["p"]) in STRONG_POLICIES && policy["t"] != "y" && pct > 0
        val partial = strong && pct < ScoreWeights.DMARC_FULL_PCT
        val policyPoints = when {
            !strong -> 0
            partial -> rules[ScoreRule.EMAIL_POLICY_PARTIAL]
            else -> rules[ScoreRule.EMAIL_POLICY]
        }
        val earned = spfPoints + (if (hasDmarc) rules[ScoreRule.EMAIL_DMARC] else 0) + policyPoints
        // A wrong SPF is a mistake of its own. A missing one is excused, and "-all" is the right one here.
        val excused = noMail && !spfDuplicated && (!hasSpf || qualifier == '-')
        val points = if (excused) maxOf(earned, minOf(rules[ScoreRule.EMAIL_NO_MAIL], weight)) else earned
        val spfText = if (spfDuplicated) {
            texts.get(R.string.email_spf_duplicated)
        } else {
            spfLine(hasSpf, qualifier, noRule)
        }
        val dmarcText = if (dmarcDuplicated) {
            texts.get(R.string.email_dmarc_duplicated)
        } else {
            dmarcLine(hasDmarc, strong, partial)
        }
        return Check(
            id = ID,
            title = Checks.title(texts, ID),
            state = stateForPoints(points, weight),
            summary = texts.get(if (excused && !hasDmarc) R.string.email_summary_no_mail else summary(points, spfPoints, strong)),
            detail = "$spfText\n$dmarcText\n\n" + texts.get(R.string.email_explanation),
            points = points,
            weight = weight,
        )
    }

    /** The qualifier of the "all" term that ends an SPF record: "-", "~", "?" or "+" (a bare "all" is "+"); null if none. */
    private fun allQualifier(spf: String): Char? {
        val term = spf.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).lastOrNull { it.endsWith("all") && it.length <= 4 }
            ?: return null
        return if (term == "all") '+' else term.first().takeIf { it in "-~?+" }
    }

    /** True if the SPF record hands the decision to another record with "redirect=". */
    private fun hasRedirect(spf: String): Boolean =
        spf.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).any { it.startsWith("redirect=") }

    /** [noRule]: the record has no "all" term and no "redirect=", so it is neutral. */
    private fun spfPoints(qualifier: Char?, noRule: Boolean, rules: ScoreRules): Int = when {
        qualifier == '+' -> 0
        qualifier == '?' || noRule -> rules[ScoreRule.EMAIL_SPF_NEUTRAL]
        else -> rules[ScoreRule.EMAIL_SPF] // -all, ~all, or a record with redirect=
    }

    @StringRes
    private fun summary(points: Int, spfPoints: Int, strong: Boolean): Int = when {
        spfPoints > 0 && strong -> R.string.email_summary_protected
        points > 0 -> R.string.email_summary_partial
        else -> R.string.email_summary_none
    }

    private fun spfLine(present: Boolean, qualifier: Char?, noRule: Boolean): String = texts.get(
        when {
            !present -> R.string.email_spf_missing
            qualifier == '+' -> R.string.email_spf_pass_all
            qualifier == '?' -> R.string.email_spf_neutral_all
            noRule -> R.string.email_spf_no_rule
            else -> R.string.email_spf_present
        },
    )

    private fun dmarcLine(present: Boolean, strong: Boolean, partial: Boolean): String = texts.get(
        when {
            strong && partial -> R.string.email_dmarc_partial
            strong -> R.string.email_dmarc_strong
            present -> R.string.email_dmarc_monitor
            else -> R.string.email_dmarc_missing
        },
    )

    private fun beginsWith(record: String?, prefix: String): Boolean =
        record?.trim()?.lowercase(Locale.ROOT)?.startsWith(prefix) == true

    /** The "name=value" tags of a DMARC record, in lower case and without spaces around them. */
    private fun tags(dmarc: String): Map<String, String> = dmarc.split(';')
        .filter { '=' in it }
        .map { it.lowercase(Locale.ROOT) }
        .map { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        .distinctBy { it.first }
        .toMap()

    private companion object {
        const val ID = CheckId.EMAIL
        val STRONG_POLICIES = setOf("quarantine", "reject")
    }
}
