package pt.ismai.farol.domain

import androidx.annotation.StringRes
import pt.ismai.farol.R

/** What a [ScoreRule] belongs to; the settings screen shows each group together. */
enum class RuleGroup { LIMITS, LEVELS, CERTIFICATE, AGE, HEADERS, EMAIL, EXPOSURE, REPUTATION }

/**
 * Every number of the calculation, besides the six weights and the four main limits, that a user may
 * change. [default] is the Farol recommendation (see [ScoreWeights]).
 *
 * The order is the saved form (see [ScoreSettings.encode] and `firestore.rules`): never reorder.
 */
enum class ScoreRule(val group: RuleGroup, val default: Int, val min: Int, val max: Int, @StringRes val label: Int) {
    CAP_RECENT(RuleGroup.LIMITS, ScoreWeights.CAP_AGE_RECENT, 0, 100, R.string.rule_cap_recent),
    CAP_YOUNG(RuleGroup.LIMITS, ScoreWeights.CAP_AGE_YOUNG, 0, 100, R.string.rule_cap_young),
    CAP_AGE_UNKNOWN(RuleGroup.LIMITS, ScoreWeights.CAP_AGE_UNKNOWN, 0, 100, R.string.rule_cap_age_unknown),
    CAP_SHARED_HOST(RuleGroup.LIMITS, ScoreWeights.CAP_SHARED_HOST, 0, 100, R.string.rule_cap_shared_host),
    CAP_FEW_ENGINES(RuleGroup.LIMITS, ScoreWeights.CAP_FEW_MALICIOUS, 0, 100, R.string.rule_cap_few_engines),
    CAP_HTTP(RuleGroup.LIMITS, ScoreWeights.CAP_HTTP_DOWNGRADE, 0, 100, R.string.rule_cap_http),
    CAP_IP(RuleGroup.LIMITS, ScoreWeights.CAP_IP, 0, 100, R.string.rule_cap_ip),
    CAP_IMITATION(RuleGroup.LIMITS, ScoreWeights.CAP_IMITATION, 0, 100, R.string.rule_cap_imitation),

    GOOD_FROM(RuleGroup.LEVELS, Verdict.GOOD_FROM, 1, 100, R.string.rule_good_from),
    WARNING_FROM(RuleGroup.LEVELS, Verdict.WARNING_FROM, 0, 100, R.string.rule_warning_from),
    MIN_CHECKS(RuleGroup.LEVELS, ScoreWeights.MIN_ANSWERED_CHECKS, 1, 6, R.string.rule_min_checks),
    /** The only rule that raises a score; 0 switches it off. */
    FLOOR(RuleGroup.LEVELS, ScoreWeights.CONFIGURATION_FLOOR, 0, 100, R.string.rule_floor),

    CERT_DAYS_SAFE(RuleGroup.CERTIFICATE, ScoreWeights.CERT_DAYS_SAFE, 0, 398, R.string.rule_cert_days_safe),
    CERT_DAYS_CRITICAL(RuleGroup.CERTIFICATE, ScoreWeights.CERT_DAYS_CRITICAL, 0, 398, R.string.rule_cert_days_critical),
    CERT_POINTS_MEDIUM(RuleGroup.CERTIFICATE, ScoreWeights.CERT_POINTS_MEDIUM, 0, ScoreWeights.CERTIFICATE, R.string.rule_cert_points_medium),
    CERT_POINTS_CRITICAL(RuleGroup.CERTIFICATE, ScoreWeights.CERT_POINTS_CRITICAL, 0, ScoreWeights.CERTIFICATE, R.string.rule_cert_points_critical),

    AGE_DAYS_OLD(RuleGroup.AGE, ScoreWeights.AGE_DAYS_OLD, 0, 3650, R.string.rule_age_days_old),
    AGE_DAYS_MEDIUM(RuleGroup.AGE, ScoreWeights.AGE_DAYS_MEDIUM, 0, 3650, R.string.rule_age_days_medium),
    AGE_DAYS_YOUNG(RuleGroup.AGE, ScoreWeights.AGE_DAYS_YOUNG, 0, 3650, R.string.rule_age_days_young),
    AGE_POINTS_MEDIUM(RuleGroup.AGE, ScoreWeights.AGE_POINTS_MEDIUM, 0, ScoreWeights.DOMAIN_AGE, R.string.rule_age_points_medium),
    AGE_POINTS_YOUNG(RuleGroup.AGE, ScoreWeights.AGE_POINTS_YOUNG, 0, ScoreWeights.DOMAIN_AGE, R.string.rule_age_points_young),

    HEADER_HSTS(RuleGroup.HEADERS, ScoreWeights.HEADER_HSTS, 0, 20, R.string.rule_header_hsts),
    HEADER_HSTS_WEAK(RuleGroup.HEADERS, ScoreWeights.HEADER_HSTS_WEAK, 0, 20, R.string.rule_header_hsts_weak),
    HSTS_DAYS(RuleGroup.HEADERS, ScoreWeights.HSTS_MIN_DAYS, 0, 730, R.string.rule_hsts_days),
    HEADER_CSP(RuleGroup.HEADERS, ScoreWeights.HEADER_CSP, 0, 20, R.string.rule_header_csp),
    HEADER_CONTENT_TYPE(RuleGroup.HEADERS, ScoreWeights.HEADER_CONTENT_TYPE, 0, 20, R.string.rule_header_content_type),
    HEADER_FRAME(RuleGroup.HEADERS, ScoreWeights.HEADER_FRAME, 0, 20, R.string.rule_header_frame),
    HEADER_REFERRER(RuleGroup.HEADERS, ScoreWeights.HEADER_REFERRER, 0, 20, R.string.rule_header_referrer),
    HEADERS_OK_PERCENT(RuleGroup.HEADERS, ScoreWeights.HEADERS_OK_PERCENT, 1, 100, R.string.rule_headers_ok),

    EMAIL_SPF(RuleGroup.EMAIL, ScoreWeights.EMAIL_SPF, 0, 20, R.string.rule_email_spf),
    EMAIL_SPF_NEUTRAL(RuleGroup.EMAIL, ScoreWeights.EMAIL_SPF_NEUTRAL, 0, 20, R.string.rule_email_spf_neutral),
    EMAIL_DMARC(RuleGroup.EMAIL, ScoreWeights.EMAIL_DMARC, 0, 20, R.string.rule_email_dmarc),
    EMAIL_POLICY(RuleGroup.EMAIL, ScoreWeights.EMAIL_DMARC_POLICY, 0, 20, R.string.rule_email_policy),
    EMAIL_POLICY_PARTIAL(RuleGroup.EMAIL, ScoreWeights.EMAIL_DMARC_POLICY_PARTIAL, 0, 20, R.string.rule_email_policy_partial),
    EMAIL_NO_MAIL(RuleGroup.EMAIL, ScoreWeights.EMAIL_NO_MAIL_MIN, 0, 60, R.string.rule_email_no_mail),

    PORT_PENALTY(RuleGroup.EXPOSURE, ScoreWeights.EXPOSURE_PORT_PENALTY, 0, ScoreWeights.EXPOSURE, R.string.rule_port_penalty),
    CRITICAL_CVES(RuleGroup.EXPOSURE, ScoreWeights.EXPOSURE_CRITICAL_CVES, 1, 100, R.string.rule_critical_cves),

    REPUTATION_SUSPICIOUS(RuleGroup.REPUTATION, ScoreWeights.REPUTATION_POINTS_SUSPICIOUS, 0, ScoreWeights.REPUTATION, R.string.rule_reputation_suspicious),
    REPUTATION_FEW(RuleGroup.REPUTATION, ScoreWeights.REPUTATION_POINTS_FEW_MALICIOUS, 0, ScoreWeights.REPUTATION, R.string.rule_reputation_few),
    REPUTATION_FEW_ENGINES(RuleGroup.REPUTATION, ScoreWeights.REPUTATION_MANY_MALICIOUS, 0, 100, R.string.rule_reputation_few_engines),
    ;

    companion object {
        /** The first of each pair may not be higher than the second. */
        val ORDER: List<Pair<ScoreRule, ScoreRule>> = listOf(
            WARNING_FROM to GOOD_FROM,
            CERT_DAYS_CRITICAL to CERT_DAYS_SAFE,
            AGE_DAYS_YOUNG to AGE_DAYS_MEDIUM,
            AGE_DAYS_MEDIUM to AGE_DAYS_OLD,
            HEADER_HSTS_WEAK to HEADER_HSTS,
            EMAIL_SPF_NEUTRAL to EMAIL_SPF,
            EMAIL_POLICY_PARTIAL to EMAIL_POLICY,
        )

        /** Limits that also stay under the user's own "Good" while they are on. */
        val BELOW_GOOD = setOf(CAP_YOUNG, CAP_IMITATION)

        /** What each of these two checks can earn is the sum of its parts, which cannot be zero. */
        val HEADER_PARTS = listOf(HEADER_HSTS, HEADER_CSP, HEADER_CONTENT_TYPE, HEADER_FRAME, HEADER_REFERRER)
        val EMAIL_PARTS = listOf(EMAIL_SPF, EMAIL_DMARC, EMAIL_POLICY)
    }
}

/**
 * The user's own calculation rules. [values] follow [ScoreRule.entries]; [ports] are the open ports
 * that take no points from a website; with [limitsOn] false no result holds the score down.
 */
data class ScoreRules(
    val values: List<Int> = ScoreRule.entries.map { it.default },
    val ports: Set<Int> = ScoreWeights.EXPECTED_PORTS,
    val limitsOn: Boolean = true,
) {
    operator fun get(rule: ScoreRule): Int = values[rule.ordinal]

    /** Not brought up to [ScoreRule.min]: a number being typed may be too low for a moment. */
    fun with(rule: ScoreRule, value: Int): ScoreRules =
        copy(values = values.toMutableList().also { it[rule.ordinal] = value.coerceIn(0, rule.max) })

    val headerPoints: Int get() = ScoreRule.HEADER_PARTS.sumOf { get(it) }
    val emailPoints: Int get() = ScoreRule.EMAIL_PARTS.sumOf { get(it) }

    /** The limit [rule] sets; those in [ScoreRule.BELOW_GOOD] never let a score reach "Good". */
    fun limit(rule: ScoreRule): Int {
        val limit = get(rule)
        val follows = rule in ScoreRule.BELOW_GOOD && limit < ScoreSettings.MAX_CAP
        return if (follows) minOf(limit, levels.goodFrom - 1) else limit
    }

    val levels: VerdictLevels get() = VerdictLevels(get(ScoreRule.GOOD_FROM), get(ScoreRule.WARNING_FROM))

    /** The rules that cannot be saved as they are. */
    val problems: List<ScoreRule>
        get() = ScoreRule.entries.filter { get(it) !in it.min..it.max } +
            ScoreRule.ORDER.filter { (low, high) -> get(low) > get(high) }.map { it.first } +
            listOfNotNull(ScoreRule.HEADER_HSTS.takeIf { headerPoints == 0 }, ScoreRule.EMAIL_SPF.takeIf { emailPoints == 0 })

    val portsValid: Boolean get() = ports.size <= MAX_PORTS && ports.all { it in PORT_RANGE }

    val isValid: Boolean get() = values.size == ScoreRule.entries.size && problems.isEmpty() && portsValid

    /**
     * True if the checks of two analyses earned their points under the same rules. The limits and the
     * levels act on the points afterwards, so they do not matter here.
     */
    fun sameEvaluation(other: ScoreRules): Boolean = ports == other.ports &&
        ScoreRule.entries.all { it.group == RuleGroup.LIMITS || it.group == RuleGroup.LEVELS || get(it) == other[it] }

    companion object {
        val DEFAULT = ScoreRules()

        /** The recommended rules with some changed. */
        fun of(vararg changes: Pair<ScoreRule, Int>): ScoreRules =
            changes.fold(DEFAULT) { rules, (rule, value) -> rules.with(rule, value) }

        const val MAX_PORTS = 30
        val PORT_RANGE = 1..65_535

        /** Every number in [text]; one that is no port is kept, so that the settings read as invalid. */
        fun parsePorts(text: String): Set<Int> =
            Regex("[0-9]+").findAll(text).map { it.value.toIntOrNull() ?: Int.MAX_VALUE }.toSortedSet()
    }
}
