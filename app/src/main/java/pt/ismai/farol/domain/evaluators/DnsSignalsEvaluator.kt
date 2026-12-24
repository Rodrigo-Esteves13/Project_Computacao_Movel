package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * Informative: weight 0, never changes the score. Each signal is true, false, or null when it could
 * not be read; with nothing readable the check is UNAVAILABLE. WARNING if neither DNSSEC nor CAA is
 * in place, OK otherwise. IPv6 is only reported.
 */
class DnsSignalsEvaluator(private val texts: Texts) {

    fun evaluate(dnssec: Boolean?, caa: Boolean?, ipv6: Boolean?): Check {
        if (dnssec == null && caa == null && ipv6 == null) {
            return Checks.unavailable(texts, ID, texts.get(R.string.dns_nothing_read))
        }
        val lines = listOfNotNull(
            dnssec?.let { texts.get(if (it) R.string.dns_dnssec_on else R.string.dns_dnssec_off) },
            caa?.let { texts.get(if (it) R.string.dns_caa_set else R.string.dns_caa_not_set) },
            ipv6?.let { texts.get(if (it) R.string.dns_ipv6_yes else R.string.dns_ipv6_no) },
        )
        val summary = listOfNotNull(
            dnssec?.let { texts.get(if (it) R.string.dns_summary_dnssec_on else R.string.dns_summary_dnssec_off) },
            caa?.let { texts.get(if (it) R.string.dns_summary_caa_set else R.string.dns_summary_caa_not_set) },
            ipv6?.let { texts.get(if (it) R.string.dns_summary_ipv6_yes else R.string.dns_summary_ipv6_no) },
        ).joinToString(", ")
        val hardened = dnssec == true || caa == true
        return Check(
            id = ID,
            title = Checks.title(texts, ID),
            state = if (hardened) CheckState.OK else CheckState.WARNING,
            summary = texts.get(R.string.dns_summary_expert, summary),
            detail = lines.joinToString("\n") + "\n\n" + texts.get(R.string.dns_explanation),
            points = 0,
            weight = ScoreWeights.DNS_SIGNALS,
        )
    }

    private companion object {
        const val ID = CheckId.DNS_SIGNALS
    }
}
