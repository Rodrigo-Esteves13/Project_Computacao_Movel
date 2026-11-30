package pt.ismai.farol.domain

import androidx.annotation.StringRes
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check

/** Canonical titles by id and a shortcut for UNAVAILABLE (weight 0, does not count toward the score). */
object Checks {
    /** The title resource of a check, or null for an unknown id. */
    @StringRes
    fun titleRes(id: String): Int? = when (id) {
        CheckId.CERTIFICATE -> R.string.check_title_certificate
        CheckId.AGE -> R.string.check_title_age
        CheckId.HEADERS -> R.string.check_title_headers
        CheckId.EMAIL -> R.string.check_title_email
        CheckId.EXPOSURE -> R.string.check_title_exposure
        CheckId.IP_OWNER -> R.string.check_title_ip_owner
        CheckId.REPUTATION -> R.string.check_title_reputation
        CheckId.DNS_SIGNALS -> R.string.check_title_dns_signals
        CheckId.REDIRECT -> R.string.check_title_redirect
        else -> null
    }

    /** An unknown id is its own title. */
    fun title(texts: Texts, id: String): String = titleRes(id)?.let { texts.get(it) } ?: id

    fun unavailable(texts: Texts, id: String, reason: String): Check = Check(
        id = id,
        title = title(texts, id),
        state = CheckState.UNAVAILABLE,
        summary = texts.get(R.string.check_unavailable_summary),
        detail = reason,
        points = 0,
        weight = 0,
    )
}
