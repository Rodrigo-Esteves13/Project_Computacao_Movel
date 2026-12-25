package pt.ismai.farol.domain

import androidx.annotation.StringRes
import pt.ismai.farol.R

/** The sentence that explains a [ScoreCap]; "%1$d" is the limit. */
object ScoreCapText {
    @StringRes
    fun of(cap: ScoreCap): Int = when (cap.reason) {
        CapReason.CERTIFICATE -> R.string.cap_certificate
        CapReason.EXPOSURE -> R.string.cap_exposure
        CapReason.REPUTATION -> R.string.cap_reputation
        CapReason.REDIRECT -> R.string.cap_redirect
        CapReason.RECENT_DOMAIN -> R.string.cap_age_recent
        CapReason.YOUNG_DOMAIN -> R.string.cap_age_young
        CapReason.UNKNOWN_AGE -> R.string.cap_age_unknown
        CapReason.IP_ADDRESS -> R.string.cap_ip
        CapReason.SHARED_HOST -> R.string.cap_shared_host
        CapReason.FEW_ENGINES -> R.string.cap_few_engines
        CapReason.HTTP_DOWNGRADE -> R.string.cap_http_downgrade
        CapReason.IMITATION -> R.string.cap_imitation
    }
}
