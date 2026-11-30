package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * MTA-STS and TLS-RPT: records that ask other mail servers to deliver mail to this domain over TLS
 * and to report failures. Informative only: they never change the email points. A value is null when
 * the lookup failed, so nothing is claimed about it.
 */
class EmailExtras(private val texts: Texts) {
    fun note(mtaSts: Boolean?, tlsRpt: Boolean?): String? {
        val lines = listOfNotNull(
            mtaSts?.let { texts.get(if (it) R.string.email_mta_sts_present else R.string.email_mta_sts_not_set) },
            tlsRpt?.let { texts.get(if (it) R.string.email_tls_rpt_present else R.string.email_tls_rpt_not_set) },
        )
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }
}
