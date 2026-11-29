package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import java.util.Locale

/**
 * Weight 20. spf/dmarc = already-cleaned TXT record text, or null if absent.
 * SPF (v=spf1) 8 (4 if it is neutral: it ends in ?all, or has no "all" and no "redirect="; 0 if it ends
 * in +all because anyone may send), DMARC (v=DMARC1) 6, DMARC with p=quarantine or p=reject 6 (3 if pct
 * is below 100). A domain with more than one SPF or DMARC record gets nothing for that record.
 */
object EmailEvaluator {
    private const val ID = CheckId.EMAIL
    private const val WEIGHT = ScoreWeights.EMAIL
    private val STRONG_POLICIES = setOf("quarantine", "reject")

    private const val EXPLANATION = "SPF and DMARC are public records that say who may send email on behalf of " +
        "this domain. Without them, it is easier for someone to send fake emails pretending to be this site."

    /**
     * [dmarcInherited]: the DMARC record belongs to a parent domain, so its "sp=" policy applies if present.
     * [spfDuplicated] and [dmarcDuplicated]: the domain publishes more than one such record.
     */
    fun evaluate(
        spf: String?,
        dmarc: String?,
        dmarcInherited: Boolean = false,
        spfDuplicated: Boolean = false,
        dmarcDuplicated: Boolean = false,
    ): Check {
        val hasSpf = !spfDuplicated && beginsWith(spf, "v=spf1")
        val qualifier = allQualifier(spf.orEmpty())
        val noRule = qualifier == null && !hasRedirect(spf.orEmpty())
        val spfPoints = if (hasSpf) spfPoints(qualifier, noRule) else 0
        val policy = tags(dmarc.orEmpty())
        val hasDmarc = !dmarcDuplicated && policy["v"] == "dmarc1"
        val inherited = if (dmarcInherited) policy["sp"] else null
        val strong = hasDmarc && (inherited ?: policy["p"]) in STRONG_POLICIES
        val partial = strong && (policy["pct"]?.toIntOrNull() ?: ScoreWeights.DMARC_FULL_PCT) < ScoreWeights.DMARC_FULL_PCT
        val policyPoints = when {
            !strong -> 0
            partial -> ScoreWeights.EMAIL_DMARC_POLICY_PARTIAL
            else -> ScoreWeights.EMAIL_DMARC_POLICY
        }
        val points = spfPoints + (if (hasDmarc) ScoreWeights.EMAIL_DMARC else 0) + policyPoints
        val spfText = if (spfDuplicated) {
            "SPF: there is more than one SPF record, which makes it invalid."
        } else {
            spfLine(hasSpf, qualifier, noRule)
        }
        val dmarcText = if (dmarcDuplicated) {
            "DMARC: there is more than one DMARC record, so receivers ignore them."
        } else {
            dmarcLine(hasDmarc, strong, partial)
        }
        return Check(
            id = ID,
            title = Checks.title(ID),
            state = stateForPoints(points, WEIGHT),
            summary = summary(hasSpf, hasDmarc, strong),
            detail = "$spfText\n$dmarcText\n\n$EXPLANATION",
            points = points,
            weight = WEIGHT,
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
    private fun spfPoints(qualifier: Char?, noRule: Boolean): Int = when {
        qualifier == '+' -> 0
        qualifier == '?' || noRule -> ScoreWeights.EMAIL_SPF_NEUTRAL
        else -> ScoreWeights.EMAIL_SPF // -all, ~all, or a record with redirect=
    }

    private fun summary(spf: Boolean, dmarc: Boolean, strong: Boolean): String = when {
        spf && strong -> "Protected against fake emails"
        spf || dmarc -> "Partial protection against fake emails"
        else -> "No protection against fake emails"
    }

    private fun spfLine(present: Boolean, qualifier: Char?, noRule: Boolean): String = when {
        !present -> "SPF: missing."
        qualifier == '+' -> "SPF: present, but it ends in +all, which lets anyone send as this domain."
        qualifier == '?' -> "SPF: present, but it ends in ?all, which says nothing about unknown senders."
        noRule -> "SPF: present, but it has no all or redirect, so it says nothing about unknown senders."
        else -> "SPF: present."
    }

    private fun dmarcLine(present: Boolean, strong: Boolean, partial: Boolean): String = when {
        strong && partial -> "DMARC: present and strict, but it is applied to only part of the emails (pct below 100)."
        strong -> "DMARC: present and tells receivers to reject or quarantine fake emails."
        present -> "DMARC: present, but only monitors (does not block fake emails)."
        else -> "DMARC: missing."
    }

    private fun beginsWith(record: String?, prefix: String): Boolean =
        record?.trim()?.lowercase(Locale.ROOT)?.startsWith(prefix) == true

    /** The "name=value" tags of a DMARC record, in lower case and without spaces around them. */
    private fun tags(dmarc: String): Map<String, String> = dmarc.split(';')
        .filter { '=' in it }
        .map { it.lowercase(Locale.ROOT) }
        .map { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        .distinctBy { it.first }
        .toMap()
}
