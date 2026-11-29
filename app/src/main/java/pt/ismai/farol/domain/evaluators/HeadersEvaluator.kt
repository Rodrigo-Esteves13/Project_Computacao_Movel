package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import java.util.Locale

/**
 * Weight 20. HSTS 6 (3 if its max-age is shorter than 6 months, 0 if it is 0), CSP 5,
 * X-Content-Type-Options 3, X-Frame-Options (or frame-ancestors in the CSP) 3, Referrer-Policy 3.
 * A header only counts if its value really protects: a useless value earns nothing.
 * >=16 OK, >=8 WARNING, otherwise FAIL.
 */
object HeadersEvaluator {
    private const val ID = CheckId.HEADERS
    private const val WEIGHT = ScoreWeights.HEADERS
    private const val CSP = "content-security-policy"
    private const val HSTS = "strict-transport-security"
    private val MAX_AGE = Regex("max-age\\s*=\\s*\"?(\\d+)")

    private val SPACES = Regex("\\s+")

    /** CSP sources that allow any site. */
    private val OPEN_SOURCES = setOf("*", "http:", "https:")
    private val FRAME_VALUES = setOf("deny", "sameorigin")
    private val STRICT_REFERRERS = setOf(
        "no-referrer", "same-origin", "origin", "strict-origin",
        "origin-when-cross-origin", "strict-origin-when-cross-origin",
    )
    private val KNOWN_REFERRERS = STRICT_REFERRERS + setOf("unsafe-url", "no-referrer-when-downgrade")

    private const val EXPLANATION = "Security headers are instructions the site gives the browser " +
        "to protect its visitors. Not having them does not mean the site is dangerous, but it is less protected."

    /** [earned] is how many of [points] the site gets: 0 when missing or useless, less than [points] when weak. */
    private class Rule(val name: String, val points: Int, val purpose: String, val earned: (Map<String, String>) -> Int)

    private val RULES = listOf(
        Rule("Strict-Transport-Security (HSTS)", ScoreWeights.HEADER_HSTS,
            "forcing the browser to always use a secure connection") { hstsPoints(it[HSTS]) },
        Rule("Content-Security-Policy (CSP)", ScoreWeights.HEADER_CSP,
            "limiting where the page can load scripts from, which stops injection attacks") {
            full(restrictsScripts(it[CSP]), ScoreWeights.HEADER_CSP)
        },
        Rule("X-Content-Type-Options", ScoreWeights.HEADER_CONTENT_TYPE,
            "stopping the browser from guessing the type of files") {
            full(tokens(it["x-content-type-options"]).firstOrNull() == "nosniff", ScoreWeights.HEADER_CONTENT_TYPE)
        },
        Rule("X-Frame-Options", ScoreWeights.HEADER_FRAME,
            "preventing the site from being embedded in another page to trick clicks") {
            full(restrictsFraming(it), ScoreWeights.HEADER_FRAME)
        },
        Rule("Referrer-Policy", ScoreWeights.HEADER_REFERRER,
            "controlling which address is revealed to other sites") {
            full(restrictsReferrer(it["referrer-policy"]), ScoreWeights.HEADER_REFERRER)
        },
    )

    fun evaluate(headers: Map<String, String>): Check {
        val normalized = headers.entries.associate { (k, v) -> k.lowercase(Locale.ROOT).trim() to v.lowercase(Locale.ROOT) }
        val earned = RULES.map { it to it.earned(normalized) }
        val points = earned.sumOf { it.second }
        val state = when {
            points >= ScoreWeights.HEADERS_THRESHOLD_OK -> CheckState.OK
            points >= ScoreWeights.HEADERS_THRESHOLD_WARNING -> CheckState.WARNING
            else -> CheckState.FAIL
        }
        return Check(
            id = ID,
            title = Checks.title(ID),
            state = state,
            summary = "${earned.count { it.second > 0 }} of ${RULES.size} protections active",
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
            parts += "Missing or ineffective:\n" + missing.joinToString("\n") { "- ${it.name}: used for ${it.purpose}." }
        }
        if (weak.isNotEmpty()) {
            parts += "Present but weak:\n" + weak.joinToString("\n") { "- ${it.name}: it is valid for less than six months." }
        }
        if (parts.isEmpty()) parts += "The site uses all the protections checked."
        return parts.joinToString("\n\n") + "\n\n$EXPLANATION"
    }

    private fun full(present: Boolean, points: Int): Int = if (present) points else 0

    /** A CSP protects scripts if some policy limits them with script-src, or with default-src when there is none. */
    private fun restrictsScripts(csp: String?): Boolean = policies(csp).any { policy ->
        val sources = policy["script-src"] ?: policy["default-src"]
        // With 'strict-dynamic' the browser ignores the open sources.
        sources != null && ("'strict-dynamic'" in sources || isRestricted(sources))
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

    private fun isRestricted(sources: List<String>): Boolean = sources.none { it in OPEN_SOURCES }

    /** The comma separated values of a header (repeated headers arrive joined this way). */
    private fun tokens(value: String?): List<String> =
        value.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
}
