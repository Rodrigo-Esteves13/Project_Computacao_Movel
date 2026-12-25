package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreRules
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import java.util.Locale
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * Weight 25. >30 days = 25 OK; 8..30 = 15 WARNING; 0..7 = 5 WARNING (short-lived certificates are
 * judged by the fraction of their life that is left);
 * expired, SSL error or no HTTPS = 0 FAIL. HTTPS ok with no known date counts as valid.
 */
class CertificateEvaluator(private val texts: Texts) {
    /**
     * [downgradedToHttp]: the site redirected to an address without HTTPS, which caps the result at a warning.
     * [tlsVersion] only adds a line to the detail ("TLSv1.3").
     */
    fun evaluate(
        httpsOk: Boolean,
        daysRemaining: Long?,
        issuer: String?,
        sslError: String?,
        downgradedToHttp: Boolean = false,
        tlsVersion: String? = null,
        /** Days the certificate is valid for in total, when known. */
        lifetimeDays: Long? = null,
        rules: ScoreRules = ScoreRules.DEFAULT,
    ): Check {
        val base = base(httpsOk, daysRemaining, issuer, sslError, lifetimeDays, rules)
        val adjusted = if (downgradedToHttp && base.state != CheckState.FAIL) downgrade(base, rules) else base
        if (tlsVersion.isNullOrBlank()) return adjusted
        return adjusted.copy(detail = adjusted.detail + "\n" + texts.get(R.string.cert_protocol, tlsVersion))
    }

    private fun downgrade(base: Check, rules: ScoreRules): Check = base.copy(
        state = CheckState.WARNING,
        points = minOf(base.points, rules[ScoreRule.CERT_POINTS_MEDIUM]),
        summary = texts.get(R.string.cert_downgrade_summary),
        detail = texts.get(R.string.cert_downgrade_detail) + "\n\n" + base.detail,
        flag = Check.FLAG_HTTP_DOWNGRADE,
    )

    private fun base(
        httpsOk: Boolean,
        daysRemaining: Long?,
        issuer: String?,
        sslError: String?,
        lifetimeDays: Long?,
        rules: ScoreRules,
    ): Check = when {
        sslError != null -> fromError(sslError)
        !httpsOk -> create(
            CheckState.FAIL, 0, texts.get(R.string.cert_no_https_summary),
            texts.get(R.string.cert_no_https_detail),
        )
        daysRemaining == null -> create(
            CheckState.OK, WEIGHT, texts.get(R.string.cert_valid_summary),
            texts.get(R.string.cert_valid_detail) + issuedBy(issuer),
        )
        else -> byDays(daysRemaining, issuer, lifetimeDays, rules)
    }

    private fun byDays(days: Long, issuer: String?, lifetimeDays: Long?, rules: ScoreRules): Check {
        val issuedNote = issuedBy(issuer)
        // A 6-day certificate is renewed every few days: fixed limits would always call it short.
        val life = lifetimeDays?.takeIf { it > 0 }
        val critical = minOf(rules[ScoreRule.CERT_DAYS_CRITICAL].toLong(), life?.div(CRITICAL_FRACTION) ?: Long.MAX_VALUE)
        val safe = minOf(rules[ScoreRule.CERT_DAYS_SAFE].toLong(), life?.div(SAFE_FRACTION) ?: Long.MAX_VALUE)
        return when {
            days < 0 -> create(
                CheckState.FAIL, 0, texts.get(R.string.cert_expired_summary),
                texts.get(R.string.cert_expired_detail, duration(-days)) + issuedNote,
            )
            days <= critical -> create(
                CheckState.WARNING, rules[ScoreRule.CERT_POINTS_CRITICAL],
                texts.get(R.string.cert_expires_summary, duration(days)),
                texts.get(R.string.cert_expires_detail) + issuedNote,
            )
            days <= safe -> create(
                CheckState.WARNING, rules[ScoreRule.CERT_POINTS_MEDIUM],
                texts.get(R.string.cert_valid_expires_summary, duration(days)),
                texts.get(R.string.cert_month_detail) + issuedNote,
            )
            else -> create(
                CheckState.OK, WEIGHT, texts.get(R.string.cert_valid_summary),
                texts.get(R.string.cert_safe_detail, duration(days)) + issuedNote,
            )
        }
    }

    private fun fromError(error: String): Check {
        val text = error.lowercase(Locale.ROOT)
        // The name first: the host name in the message may itself contain "expir".
        val (summary, reason) = when {
            "hostname" in text || "not verified" in text ->
                R.string.cert_error_name_summary to R.string.cert_error_name_reason
            "expir" in text -> R.string.cert_expired_summary to R.string.cert_error_expired_reason
            "trust" in text || "self" in text || "certification path" in text ->
                R.string.cert_error_trust_summary to R.string.cert_error_trust_reason
            else -> R.string.cert_error_other_summary to R.string.cert_error_other_reason
        }
        val detail = texts.get(R.string.cert_error_detail, texts.get(reason))
        return create(CheckState.FAIL, 0, texts.get(summary), detail)
    }

    private fun issuedBy(issuer: String?): String =
        if (issuer.isNullOrBlank()) "" else " " + texts.get(R.string.cert_issued_by, issuer)

    private fun duration(days: Long): String = texts.plural(R.plurals.duration_days, days.toInt(), days)

    private fun create(state: CheckState, points: Int, summary: String, detail: String) = Check(
        id = ID,
        title = Checks.title(texts, ID),
        state = state,
        summary = summary,
        detail = detail + "\n\n" + texts.get(R.string.cert_explanation),
        points = points,
        weight = WEIGHT,
    )

    private companion object {
        const val ID = CheckId.CERTIFICATE
        const val WEIGHT = ScoreWeights.CERTIFICATE
        const val CRITICAL_FRACTION = 10
        const val SAFE_FRACTION = 3
    }
}
