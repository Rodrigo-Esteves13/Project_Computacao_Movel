package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreRules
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
 * The user may change these numbers: the weight is then the sum of the points of the five headers.
 */
class HeadersEvaluator(private val texts: Texts) {
    private enum class Level { MISSING, WEAK, FULL }

    /** [level]: missing also means present but useless. [points] are what the full header earns. */
    private class Rule(
        val name: String,
        val points: ScoreRule,
        @StringRes val purpose: Int,
        val level: (headers: Map<String, String>, rules: ScoreRules) -> Level,
    )

    private val rules = listOf(
        Rule("Strict-Transport-Security (HSTS)", ScoreRule.HEADER_HSTS,
            R.string.headers_purpose_hsts) { headers, rules -> hstsLevel(headers[HSTS], rules[ScoreRule.HSTS_DAYS]) },
        Rule("Content-Security-Policy (CSP)", ScoreRule.HEADER_CSP,
            R.string.headers_purpose_csp) { headers, _ ->
            full(restrictsScripts(headers[CSP]))
        },
        Rule("X-Content-Type-Options", ScoreRule.HEADER_CONTENT_TYPE,
            R.string.headers_purpose_content_type) { headers, _ ->
            full(tokens(headers["x-content-type-options"]).firstOrNull() == "nosniff")
        },
        Rule("X-Frame-Options", ScoreRule.HEADER_FRAME,
            R.string.headers_purpose_frame) { headers, _ ->
            full(restrictsFraming(headers))
        },
        Rule("Referrer-Policy", ScoreRule.HEADER_REFERRER,
            R.string.headers_purpose_referrer) { headers, _ ->
            full(restrictsReferrer(headers["referrer-policy"]))
        },
    )

    fun evaluate(headers: Map<String, String>, userRules: ScoreRules = ScoreRules.DEFAULT): Check {
        val normalized = headers.entries.associate { (k, v) -> k.lowercase(Locale.ROOT).trim() to v.lowercase(Locale.ROOT) }
        val found = rules.map { it to it.level(normalized, userRules) }
        val points = found.sumOf { (rule, level) ->
            when (level) {
                Level.FULL -> userRules[rule.points]
                Level.WEAK -> userRules[ScoreRule.HEADER_HSTS_WEAK] // only HSTS has a weak form
                Level.MISSING -> 0
            }
        }
        val weight = userRules.headerPoints
        val fine = points * PERCENT >= userRules[ScoreRule.HEADERS_OK_PERCENT] * weight
        val state = if (fine) CheckState.OK else CheckState.WARNING
        return Check(
            id = ID,
            title = Checks.title(texts, ID),
            state = state,
            summary = texts.get(R.string.headers_summary, found.count { it.second != Level.MISSING }, rules.size),
            detail = detail(
                missing = found.filter { it.second == Level.MISSING }.map { it.first },
                weak = found.filter { it.second == Level.WEAK }.map { it.first },
                hstsDays = userRules[ScoreRule.HSTS_DAYS],
            ),
            points = points,
            weight = weight,
        )
    }

    /**
     * HSTS only protects for as long as its max-age: under [minDays] it is weak, 0 switches it off,
     * and without a readable max-age the browser ignores the header.
     */
    private fun hstsLevel(value: String?, minDays: Int): Level {
        if (value.isNullOrBlank()) return Level.MISSING
        val seconds = MAX_AGE.find(value)?.groupValues?.get(1)?.toLongOrNull() ?: return Level.MISSING
        return when {
            seconds <= 0 -> Level.MISSING
            seconds < minDays * SECONDS_PER_DAY -> Level.WEAK
            else -> Level.FULL
        }
    }

    private fun detail(missing: List<Rule>, weak: List<Rule>, hstsDays: Int): String {
        val parts = mutableListOf<String>()
        if (missing.isNotEmpty()) {
            parts += texts.get(R.string.headers_missing_title) + "\n" + missing.joinToString("\n") {
                texts.get(R.string.headers_missing_line, it.name, texts.get(it.purpose))
            }
        }
        if (weak.isNotEmpty()) {
            parts += texts.get(R.string.headers_weak_title) + "\n" +
                weak.joinToString("\n") { texts.get(R.string.headers_weak_line, it.name, hstsDays) }
        }
        if (parts.isEmpty()) parts += texts.get(R.string.headers_all_present)
        return parts.joinToString("\n\n") + "\n\n" + texts.get(R.string.headers_explanation)
    }

    private fun full(present: Boolean): Level = if (present) Level.FULL else Level.MISSING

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
        const val PERCENT = 100
        const val SECONDS_PER_DAY = 86_400L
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
