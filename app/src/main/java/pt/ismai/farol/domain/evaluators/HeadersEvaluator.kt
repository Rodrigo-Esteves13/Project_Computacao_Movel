package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import java.util.Locale
import androidx.annotation.StringRes
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * Weight 20. HSTS 6 (3 if its max-age is shorter than 6 months, 0 if it is 0), CSP 5,
 * X-Content-Type-Options 3, X-Frame-Options (or frame-ancestors in the CSP) 3, Referrer-Policy 3.
 * A header only counts if its value really protects: a useless value earns nothing.
 * >=16 OK, otherwise WARNING: missing headers make a site less protected, never dangerous.
 */
class HeadersEvaluator(private val texts: Texts) {
    /** [earned] is how many of [points] the site gets: 0 when missing or useless, less than [points] when weak. */
    private class Rule(
        val name: String,
        val points: Int,
        @StringRes val purpose: Int,
        val earned: (Map<String, String>) -> Int,
    )

    private val rules = listOf(
        Rule("Strict-Transport-Security (HSTS)", ScoreWeights.HEADER_HSTS,
            R.string.headers_purpose_hsts) { hstsPoints(it[HSTS]) },
        Rule("Content-Security-Policy (CSP)", ScoreWeights.HEADER_CSP,
            R.string.headers_purpose_csp) {
            full(restrictsScripts(it[CSP]), ScoreWeights.HEADER_CSP)
        },
        Rule("X-Content-Type-Options", ScoreWeights.HEADER_CONTENT_TYPE,
            R.string.headers_purpose_content_type) {
            full(tokens(it["x-content-type-options"]).firstOrNull() == "nosniff", ScoreWeights.HEADER_CONTENT_TYPE)
        },
        Rule("X-Frame-Options", ScoreWeights.HEADER_FRAME,
            R.string.headers_purpose_frame) {
            full(restrictsFraming(it), ScoreWeights.HEADER_FRAME)
        },
        Rule("Referrer-Policy", ScoreWeights.HEADER_REFERRER,
            R.string.headers_purpose_referrer) {
            full(restrictsReferrer(it["referrer-policy"]), ScoreWeights.HEADER_REFERRER)
        },
    )

    fun evaluate(headers: Map<String, String>): Check {
        val normalized = headers.entries.associate { (k, v) -> k.lowercase(Locale.ROOT).trim() to v.lowercase(Locale.ROOT) }
        val earned = rules.map { it to it.earned(normalized) }
        val points = earned.sumOf { it.second }
        val state = if (points >= ScoreWeights.HEADERS_THRESHOLD_OK) CheckState.OK else CheckState.WARNING
        return Check(
            id = ID,
            title = Checks.title(texts, ID),
            state = state,
            summary = texts.get(R.string.headers_summary, earned.count { it.second > 0 }, rules.size),
            detail = detail(
                missing = earned.filter { it.second == 0 }.map { it.first },
                weak = earned.filter { it.second in 1 until it.first.points }.map { it.first },
            ),
            points = points,
            weight = WEIGHT,
        )
    }

    /**
     * HSTS only protects for as long as its max-age: under 6 months it is weak, 0 switches it off,
     * and without a readable max-age the browser ignores the header.
     */
    private fun hstsPoints(value: String?): Int {
        if (value.isNullOrBlank()) return 0
        val seconds = MAX_AGE.find(value)?.groupValues?.get(1)?.toLongOrNull() ?: return 0
        return when {
            seconds <= 0 -> 0
            seconds < ScoreWeights.HSTS_MIN_MAX_AGE_S -> ScoreWeights.HEADER_HSTS_WEAK
            else -> ScoreWeights.HEADER_HSTS
        }
    }

    private fun detail(missing: List<Rule>, weak: List<Rule>): String {
        val parts = mutableListOf<String>()
        if (missing.isNotEmpty()) {
            parts += texts.get(R.string.headers_missing_title) + "\n" + missing.joinToString("\n") {
                texts.get(R.string.headers_missing_line, it.name, texts.get(it.purpose))
            }
        }
        if (weak.isNotEmpty()) {
            parts += texts.get(R.string.headers_weak_title) + "\n" +
                weak.joinToString("\n") { texts.get(R.string.headers_weak_line, it.name) }
        }
        if (parts.isEmpty()) parts += texts.get(R.string.headers_all_present)
        return parts.joinToString("\n\n") + "\n\n" + texts.get(R.string.headers_explanation)
    }

    private fun full(present: Boolean, points: Int): Int = if (present) points else 0

    /** A CSP protects scripts if some policy limits them with script-src, or with default-src when there is none. */
    private fun restrictsScripts(csp: String?): Boolean = policies(csp).any { policy ->
        val sources = policy["script-src"] ?: policy["default-src"]
        // With 'strict-dynamic' the browser ignores the open sources.
        sources != null && ("'strict-dynamic'" in sources || restrictsInjection(sources))
    }

    /** frame-ancestors in the CSP replaces X-Frame-Options, so when it exists only it is judged. */
    private fun restrictsFraming(headers: Map<String, String>): Boolean {
        val ancestors = policies(headers[CSP]).mapNotNull { it["frame-ancestors"] }
        if (ancestors.isNotEmpty()) return ancestors.any { isRestricted(it) }
        val options = tokens(headers["x-frame-options"])
        return options.isNotEmpty() && options.all { it in FRAME_VALUES }
    }

    /** The browser applies the last value it recognizes. */
    private fun restrictsReferrer(value: String?): Boolean =
        tokens(value).lastOrNull { it in KNOWN_REFERRERS } in STRICT_REFERRERS

    /** Each policy of the CSP as directive name -> sources. Only the first copy of a directive counts. */
    private fun policies(csp: String?): List<Map<String, List<String>>> = tokens(csp).map { policy ->
        policy.split(';')
            .map { it.trim().split(SPACES) }
            .distinctBy { it.first() }
            .associate { it.first() to it.drop(1) }
    }

    /** Inline scripts and "any HTTPS host" let injected code run. Browsers ignore inline next to a nonce or hash. */
    private fun restrictsInjection(sources: List<String>): Boolean = isRestricted(sources) &&
        sources.none { it == "https://*" || it == "http://*" } &&
        ("'unsafe-inline'" !in sources || sources.any { it.startsWith("'nonce-") || it.startsWith("'sha") })

    private fun isRestricted(sources: List<String>): Boolean = sources.none { it in OPEN_SOURCES }

    /** The comma separated values of a header (repeated headers arrive joined this way). */
    private fun tokens(value: String?): List<String> =
        value.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private companion object {
        const val ID = CheckId.HEADERS
        const val WEIGHT = ScoreWeights.HEADERS
        const val CSP = "content-security-policy"
        const val HSTS = "strict-transport-security"
        val MAX_AGE = Regex("max-age\\s*=\\s*\"?(\\d+)")

        val SPACES = Regex("\\s+")

        /** CSP sources that allow any site. */
        val OPEN_SOURCES = setOf("*", "http:", "https:")
        val FRAME_VALUES = setOf("deny", "sameorigin")
        val STRICT_REFERRERS = setOf(
            "no-referrer", "same-origin", "origin", "strict-origin",
            "origin-when-cross-origin", "strict-origin-when-cross-origin",
        )
        val KNOWN_REFERRERS = STRICT_REFERRERS + setOf("unsafe-url", "no-referrer-when-downgrade")
    }
}
