package pt.ismai.farol.data.repository

import com.google.gson.JsonArray
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import pt.ismai.farol.data.remote.dto.DnsResponse
import pt.ismai.farol.data.remote.dto.RdapEntity
import pt.ismai.farol.data.remote.dto.RdapEvent
import pt.ismai.farol.domain.Lookalike
import pt.ismai.farol.domain.ScoreCalculator
import pt.ismai.farol.domain.ScoreRules
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.cleanTxt
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.TargetType

/** Pure logic for interpreting the responses (testable without Android). */

private const val DNS_TYPE_A = 1
private const val DNS_TYPE_MX = 15
private const val DNS_TYPE_TXT = 16
private const val DNS_TYPE_AAAA = 28
private const val DNS_TYPE_CAA = 257
private const val MAX_OCTET = 255
private const val MIN_LABELS = 2
private val REGEX_ORG = Regex("""(?:^|,)\s*O=([^,]+)""")
private val REGEX_CN = Regex("""(?:^|,)\s*CN=([^,]+)""")
private val REGEX_IPV4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

fun firstIpv4(response: DnsResponse?): String? =
    response?.answers.orEmpty()
        .filter { it.type == DNS_TYPE_A }
        .mapNotNull { it.data?.trim() }
        .firstOrNull { isIpv4(it) }

private fun isIpv4(text: String): Boolean {
    val m = REGEX_IPV4.matchEntire(text) ?: return false
    return m.groupValues.drop(1).all { it.toInt() <= MAX_OCTET }
}

/** true if the answer holds at least one IPv6 address (AAAA record). */
fun hasIpv6(response: DnsResponse?): Boolean = response?.answers.orEmpty().any { it.type == DNS_TYPE_AAAA }

/** true if the answer holds at least one CAA record (which authorities may issue certificates). */
fun hasCaa(response: DnsResponse?): Boolean = response?.answers.orEmpty().any { it.type == DNS_TYPE_CAA }

/** The TXT records of an answer, quotes removed. */
fun txtRecords(response: DnsResponse?): List<String> =
    response?.answers.orEmpty()
        .filter { it.type == DNS_TYPE_TXT }
        .mapNotNull { it.data?.cleanTxt()?.trim() }

/** First TXT record that starts with [prefix], case-insensitive. */
fun txtWithPrefix(response: DnsResponse?, prefix: String): String? =
    txtRecords(response).firstOrNull { it.startsWith(prefix, ignoreCase = true) }

/** [host] followed by all its parent domains, always keeping >= 2 labels. */
fun hostHierarchy(host: String): List<String> {
    val labels = host.trim('.').split('.')
    return (0..labels.size - MIN_LABELS).map { n -> labels.drop(n).joinToString(".") }
}

/**
 * The name a registry knows: "www.example.co.uk" gives "example.co.uk". Free hosting names such as
 * "someone.github.io" stay whole (the Public Suffix List counts "github.io" as a suffix), so they
 * never borrow the provider's age. A host that is itself a suffix is returned unchanged.
 */
fun registrationHost(host: String): String =
    "https://$host".toHttpUrlOrNull()?.topPrivateDomain() ?: host

/** MX server names ("10 aspmx.l.google.com." -> "aspmx.l.google.com"), in order of appearance. */
fun mxServers(response: DnsResponse?): List<String> =
    response?.answers.orEmpty()
        .filter { it.type == DNS_TYPE_MX }
        .mapNotNull { it.data?.trim()?.substringAfterLast(' ')?.trimEnd('.')?.lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()

private const val REGISTRATION_ACTION = "registration"
private const val EXPIRATION_ACTION = "expiration"
private const val ISO_DATE_LENGTH = 10
private const val ROLE_REGISTRANT = "registrant"
private const val POS_PROPERTIES = 1
private const val POS_VALUE = 3

/** Whole days since the oldest "registration" event; null if missing or unreadable. */
fun daysSinceRegistration(events: List<RdapEvent>?, now: Instant): Long? {
    val registeredAt = events.orEmpty()
        .filter { it.eventAction.equals(REGISTRATION_ACTION, ignoreCase = true) }
        .mapNotNull { parseDate(it.eventDate) }
        .minOrNull() ?: return null
    return ChronoUnit.DAYS.between(registeredAt, now).coerceAtLeast(0)
}

/** Whole days until the "expiration" event (negative once it passed); null if missing or unreadable. */
fun daysUntilExpiry(events: List<RdapEvent>?, now: Instant): Long? {
    val expiresAt = events.orEmpty()
        .filter { it.eventAction.equals(EXPIRATION_ACTION, ignoreCase = true) }
        .mapNotNull { parseDate(it.eventDate) }
        .maxOrNull() ?: return null
    return ChronoUnit.DAYS.between(now, expiresAt)
}

private fun parseDate(text: String?): Instant? {
    if (text.isNullOrBlank()) return null
    return runCatching { Instant.parse(text) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
        ?: runCatching {
            LocalDate.parse(text.take(ISO_DATE_LENGTH)).atStartOfDay(ZoneOffset.UTC).toInstant()
        }.getOrNull()
}

/** Registrant name (vcard fn, otherwise org) in a list of RDAP entities, searched depth-first. */
fun registrantName(entities: List<RdapEntity>?): String? {
    for (e in entities.orEmpty()) {
        val isRegistrant = e.roles.orEmpty().any { it.equals(ROLE_REGISTRANT, ignoreCase = true) }
        val name = if (isRegistrant) vcardValue(e.vcardArray, "fn") ?: vcardValue(e.vcardArray, "org") else null
        val result = name ?: registrantName(e.entities)
        if (result != null) return result
    }
    return null
}

/** Text value of a jCard field; accepts a plain value or a list (uses the first text). */
fun vcardValue(vcard: JsonArray?, field: String): String? {
    val properties = vcard?.takeIf { it.size() > POS_PROPERTIES }?.get(POS_PROPERTIES)
        ?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
    for (p in properties) {
        if (!p.isJsonArray) continue
        val arr = p.asJsonArray
        if (arr.size() <= POS_VALUE || arr[0].takeIf { it.isJsonPrimitive }?.asString != field) continue
        val v = arr[POS_VALUE]
        val text = if (v.isJsonArray) {
            v.asJsonArray.firstOrNull { it.isJsonPrimitive }?.asString
        } else {
            v.takeIf { it.isJsonPrimitive }?.asString
        }
        if (!text.isNullOrBlank()) return text.trim()
    }
    return null
}

private const val SECONDS_PER_DAY = 86_400L

/** Whole days until expiry, rounded down (so one hour after expiry is -1); null without a date. */
fun daysRemaining(expiresAt: Instant?, now: Instant): Long? =
    expiresAt?.let { Math.floorDiv(ChronoUnit.SECONDS.between(now, it), SECONDS_PER_DAY) }

/** Readable issuer name from the DN ("CN=R3,O=Lets Encrypt,C=US" -> "Lets Encrypt"). */
fun issuerName(dn: String?): String? {
    if (dn.isNullOrBlank()) return null
    val name = REGEX_ORG.find(dn)?.groupValues?.get(1) ?: REGEX_CN.find(dn)?.groupValues?.get(1)
    return (name ?: dn).trim()
}

/** The checks that produced data, by id. */
private fun answered(result: AnalysisResult): Map<String, Check> =
    result.checks.filter { it.state != CheckState.UNAVAILABLE }.associateBy { it.id }

/** true when the name of a domain looks like a known one, which limits its score. */
fun imitates(target: String, type: TargetType): Boolean = type == TargetType.DOMAIN && Lookalike.detect(target) != null

/**
 * What to compare [latest] with: each check as it was the last time it answered in [older] (newest
 * first). Time passing is not a change, so checks that differ only because of it are taken from
 * [latest]. Null when there is nothing older.
 */
fun baselineOf(older: List<AnalysisResult>, latest: AnalysisResult): AnalysisResult? {
    val previous = older.firstOrNull() ?: return null
    val merged = LinkedHashMap<String, Check>()
    var siteSeen = false
    for (result in older) {
        val checks = answered(result)
        // No Redirect card means "no redirect" only when the site answered.
        val withSite = CheckId.CERTIFICATE in checks
        checks.forEach { (id, check) -> if (id != CheckId.REDIRECT) merged.putIfAbsent(id, check) }
        if (withSite && !siteSeen) checks[CheckId.REDIRECT]?.let { merged[CheckId.REDIRECT] = it }
        siteSeen = siteSeen || withSite
    }
    val now = answered(latest)
    merged.entries.forEach { entry ->
        val current = now[entry.key]
        if (current != null && onlyTimePassed(entry.value, current)) entry.setValue(current)
    }
    if (merged == answered(previous)) return previous
    val checks = merged.values.toList()
    val score = ScoreCalculator.calculate(
        checks, ScoreSettings.decode(previous.scoreSettings), imitates(previous.target, previous.type),
    )
    return previous.copy(checks = checks, score = score)
}

/** Days counting down or up, or a renewed certificate, say nothing new about a site. */
private fun onlyTimePassed(before: Check, now: Check): Boolean = before.flag == now.flag && when (now.id) {
    CheckId.CERTIFICATE -> before.state != CheckState.FAIL && now.state != CheckState.FAIL
    // A domain only becomes recent again if it was registered anew.
    CheckId.AGE -> now.state != CheckState.FAIL || before.state == CheckState.FAIL
    else -> false
}

/**
 * true if the score or the status of a check changed compared to the previous analysis.
 * A source that did not answer says nothing about the site, so when the two analyses did not get
 * the same answers only the checks answered by both are compared.
 */
fun resultChanged(previous: AnalysisResult?, latest: AnalysisResult): Boolean {
    if (previous == null || !sameRules(previous, latest)) return false
    if (changedChecks(previous, latest).isNotEmpty()) return true
    val before = answered(previous).keys
    val after = answered(latest).keys
    if (before == after) return comparableScore(previous, latest) != latest.score
    val common = before intersect after
    val parameters = ScoreSettings.decode(latest.scoreSettings)
    val imitation = imitates(latest.target, latest.type)
    fun commonScore(r: AnalysisResult) =
        ScoreCalculator.cappedScore(r.checks.filter { it.id in common }, parameters, imitation)
    // A site that starts (or stops) redirecting elsewhere changed, though no shared check shows it.
    val redirectChanged = CheckId.CERTIFICATE in common && (CheckId.REDIRECT in before) != (CheckId.REDIRECT in after)
    return redirectChanged || commonScore(previous) != commonScore(latest)
}

/** Results of other rules, Farol's or the user's own, are not compared. */
private fun sameRules(a: AnalysisResult, b: AnalysisResult): Boolean = a.rulesVersion == b.rulesVersion && sameEvaluation(a, b)

private fun sameEvaluation(a: AnalysisResult, b: AnalysisResult): Boolean {
    fun rules(r: AnalysisResult) = ScoreSettings.decode(r.scoreSettings)?.rules ?: ScoreRules.DEFAULT
    return a.scoreSettings == b.scoreSettings || rules(a).sameEvaluation(rules(b))
}

/**
 * The score of [previous] with the parameters of [latest]: when the user changed them in between,
 * the difference in score says nothing about the site. Null if each check followed other rules, because
 * its points cannot be computed again.
 */
fun comparableScore(previous: AnalysisResult, latest: AnalysisResult): Int? = when {
    previous.scoreSettings == latest.scoreSettings -> previous.score
    !sameEvaluation(previous, latest) -> null
    else -> ScoreCalculator.calculate(
        previous.checks, ScoreSettings.decode(latest.scoreSettings), imitates(previous.target, previous.type),
    )
}

/**
 * Titles of the checks answered by both analyses whose state differs, and of a redirect that now
 * goes somewhere else.
 */
fun changedChecks(previous: AnalysisResult?, latest: AnalysisResult): List<String> {
    if (previous == null || !sameRules(previous, latest)) return emptyList()
    val before = answered(previous)
    return answered(latest).values
        .filter { check ->
            val old = before[check.id] ?: return@filter false
            old.state != check.state || (check.id == CheckId.REDIRECT && destination(old) != destination(check))
        }
        .map { it.title }
}

/**
 * Where a redirect leads: the summary ends with it in every language, and the rest of the sentence
 * changes with the language of the phone. A link shortener never says where it leads.
 */
private fun destination(redirect: Check): String? =
    if (redirect.flag == Check.FLAG_SHORTENER) null else redirect.summary.substringAfterLast(' ')

/** true if all checks are unavailable (nothing useful to save). */
fun allUnavailable(checks: List<Check>): Boolean = checks.all { it.state == CheckState.UNAVAILABLE }
