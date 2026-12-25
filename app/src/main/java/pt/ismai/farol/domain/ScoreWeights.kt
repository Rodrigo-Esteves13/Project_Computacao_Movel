package pt.ismai.farol.domain

/**
 * Score weights and thresholds (section 4 of the guide). A single place for all the numbers
 * used by the evaluators in `domain/evaluators`. They are the recommendation: the user may set others
 * (see [ScoreSettings] and [ScoreRules]).
 */
object ScoreWeights {
    // Maximum weight of each check (they add up to 115 for a domain, but the score is always normalized over the checks that answered).
    const val CERTIFICATE = 25
    const val DOMAIN_AGE = 20
    const val HEADERS = 20
    const val EMAIL = 20
    const val EXPOSURE = 15
    const val REPUTATION = 15

    /** DNS security signals are informative: they never count toward the score. */
    const val DNS_SIGNALS = 0

    /** IP owner is informative: it never counts toward the score. */
    const val IP_OWNER = 0

    /** Scale of the final score (0..100). */
    const val SCALE = 100

    // Highest score allowed when a critical check fails, whatever the other checks give.
    const val CAP_CERTIFICATE_FAIL = 40
    const val CAP_EXPOSURE_FAIL = 60
    const val CAP_REPUTATION_FAIL = 40

    /** A redirect that leaves the registered domain is not followed, and holds the score down. */
    const val CAP_REDIRECT_ELSEWHERE = 60

    // Each page these limits cover gets its other signals for free.
    const val CAP_AGE_RECENT = 60
    const val CAP_SHARED_HOST = 60
    const val CAP_FEW_MALICIOUS = 60
    const val CAP_HTTP_DOWNGRADE = 60
    /** A domain that is not old yet never reads as "Good": everything else a scam can set up for free. */
    const val CAP_AGE_YOUNG = Verdict.GOOD_FROM - 1
    /** Off (100) by default: many honest country registries publish no dates. */
    const val CAP_AGE_UNKNOWN = 100
    /** Nobody signs a bare IP address, and only its open ports are known. */
    const val CAP_IP = 60
    /** An imitated name never reads as "Good". */
    const val CAP_IMITATION = Verdict.GOOD_FROM - 1

    /** A site on an old domain with weak settings but no sign of a scam is not "Critical": the score stops here. */
    const val CONFIGURATION_FLOOR = Verdict.WARNING_FROM

    /** Version of the rules that produced a result; results of different versions are not compared. */
    const val RULES_VERSION = 13
    /** The versions that brought new limits: they do not apply to results saved before them. */
    const val LIMITS_1_2 = 12
    const val LIMITS_2_0 = 13

    /** A domain needs its certificate and at least this many scored checks to get a number. */
    const val MIN_ANSWERED_CHECKS = 3

    // Certificate: >30 days = maximum; 8..30 = medium; <=7 = short; expired or invalid = 0.
    const val CERT_DAYS_SAFE = 30
    const val CERT_DAYS_CRITICAL = 7
    const val CERT_POINTS_MEDIUM = 15
    const val CERT_POINTS_CRITICAL = 5

    // Reputation (VirusTotal engines): none = maximum; only suspicious = medium; 1..2 malicious = low;
    // more than 2 malicious = 0 and a critical result.
    const val REPUTATION_POINTS_SUSPICIOUS = 8
    const val REPUTATION_POINTS_FEW_MALICIOUS = 3
    const val REPUTATION_MANY_MALICIOUS = 2

    // Domain age: >365 days = maximum; 90..365 = medium; 30..89 = young; <30 = 0.
    const val DAYS_PER_YEAR = 365
    const val DAYS_PER_MONTH = 30
    const val AGE_DAYS_OLD = 365
    const val AGE_DAYS_MEDIUM = 90
    const val AGE_DAYS_YOUNG = 30
    const val AGE_POINTS_MEDIUM = 12
    const val AGE_POINTS_YOUNG = 6

    // Security headers (they add up to 20).
    const val HEADER_HSTS = 6
    const val HEADER_HSTS_WEAK = 3
    /** HSTS shorter than this protects too briefly to count in full. */
    const val HSTS_MIN_DAYS = 180
    const val HEADER_CSP = 5
    const val HEADER_CONTENT_TYPE = 3
    const val HEADER_FRAME = 3
    const val HEADER_REFERRER = 3
    /** Share of the header points from which the check reads as fine (16 of 20). */
    const val HEADERS_OK_PERCENT = 80

    // Email anti-spoofing (they add up to 20).
    const val EMAIL_SPF = 8
    const val EMAIL_DMARC = 6
    const val EMAIL_DMARC_POLICY = 6
    /** A neutral SPF (?all, or no "all" and no redirect) says nothing about unknown senders: half the points. */
    const val EMAIL_SPF_NEUTRAL = 4
    /** A strong DMARC policy applied to only part of the mail (pct below 100): half the points. */
    const val EMAIL_DMARC_POLICY_PARTIAL = 3
    const val DMARC_FULL_PCT = 100
    /** Least a domain without mail servers gets when SPF is missing: it has no email to protect, only its name. */
    const val EMAIL_NO_MAIL_MIN = 10

    // Exposure: starts at the maximum and loses points for each port a website is not expected to
    // have open. SSH (22) is expected: servers are managed through it, and github.com also serves git on it.
    // 8080 and 8443 are the alternative web ports, open on every site behind services such as Cloudflare.
    const val EXPOSURE_PORT_PENALTY = 3
    /** From this many possible flaws the exposure is critical. */
    const val EXPOSURE_CRITICAL_CVES = 1
    val EXPECTED_PORTS: Set<Int> = setOf(22, 80, 443, 8080, 8443)
    /** At home nobody manages a server from outside: SSH or an alternative web port deserves a look. */
    val EXPECTED_PORTS_HOME: Set<Int> = setOf(80, 443)
}
