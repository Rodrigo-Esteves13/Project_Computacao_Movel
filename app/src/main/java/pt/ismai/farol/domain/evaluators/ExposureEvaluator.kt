package pt.ismai.farol.domain.evaluators

import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreRules
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/**
 * Weight 15. A record with no ports and no CVEs = "no known ports" -> 15 points (an address that
 * InternetDB does not know is not scored in an analysis: see Checkers.exposure).
 * -3 for each port beyond the expected ones (min. 0), at most a WARNING; any CVE = 0 FAIL.
 * FAIL is kept for known flaws because it caps the total score. The user may change these numbers.
 */
class ExposureEvaluator(
    private val texts: Texts,
    private val expectedPorts: Set<Int> = ScoreWeights.EXPECTED_PORTS,
) {
    fun evaluate(
        ports: List<Int>,
        cves: List<String>,
        rules: ScoreRules = ScoreRules.DEFAULT,
        expected: Set<Int> = expectedPorts,
    ): Check {
        val openPorts = ports.distinct().sorted()
        val extra = openPorts.filterNot { it in expected }
        val vulns = cves.distinct()
        if (vulns.size >= rules[ScoreRule.CRITICAL_CVES]) {
            return withVulnerabilities(CheckState.FAIL, 0, openPorts, vulns, expected)
        }
        val points = (WEIGHT - extra.size * rules[ScoreRule.PORT_PENALTY]).coerceAtLeast(0)
        // Fewer than the user calls critical: still shown, and only the ports take points.
        if (vulns.isNotEmpty()) return withVulnerabilities(CheckState.WARNING, points, openPorts, vulns, expected)
        val summary = when {
            openPorts.isEmpty() -> texts.get(R.string.exposure_summary_no_ports)
            extra.isEmpty() -> texts.get(R.string.exposure_summary_web_only)
            else -> texts.plural(R.plurals.exposure_summary_extra_ports, extra.size, extra.size)
        }
        val state = if (points == WEIGHT) CheckState.OK else CheckState.WARNING
        return create(state, points, summary, portList(openPorts), expected)
    }

    private fun withVulnerabilities(
        state: CheckState,
        points: Int,
        openPorts: List<Int>,
        vulns: List<String>,
        expected: Set<Int>,
    ): Check {
        val summary = texts.plural(R.plurals.exposure_summary_flaws, vulns.size, vulns.size)
        val flaws = texts.get(R.string.exposure_flaws_detail, vulns.joinToString(", "))
        val text = flaws + "\n" + portList(openPorts)
        return create(state, points, summary, text, expected)
    }

    private fun portList(openPorts: List<Int>): String =
        if (openPorts.isEmpty()) {
            texts.get(R.string.exposure_no_port_record)
        } else {
            texts.get(R.string.exposure_open_ports, openPorts.joinToString(", "))
        }

    private fun create(state: CheckState, points: Int, summary: String, detail: String, expected: Set<Int>) = Check(
        id = ID,
        title = Checks.title(texts, ID),
        state = state,
        summary = summary,
        detail = detail + "\n\n" + texts.get(R.string.exposure_explanation, expected.sorted().joinToString(", ").ifEmpty { "—" }),
        points = points,
        weight = WEIGHT,
    )

    private companion object {
        const val ID = CheckId.EXPOSURE
        const val WEIGHT = ScoreWeights.EXPOSURE
    }
}
