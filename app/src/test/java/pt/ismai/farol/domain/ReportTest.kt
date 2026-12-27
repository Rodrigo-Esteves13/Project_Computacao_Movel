package pt.ismai.farol.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.domain.evaluators.AgeEvaluator
import pt.ismai.farol.domain.evaluators.EmailEvaluator
import pt.ismai.farol.domain.evaluators.ExposureEvaluator
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.TestTexts

class ReportTest {
    private val emailEvaluator = EmailEvaluator(TestTexts)

    @Test
    fun includesTargetScoreLinesAndNotice() {
        val r = AnalysisResult(
            target = "github.com",
            type = TargetType.DOMAIN,
            checks = listOf(
                emailEvaluator.evaluate("v=spf1 -all", "v=DMARC1; p=reject"),
                Checks.unavailable(TestTexts, CheckId.AGE, "no data"),
            ),
            score = 100,
            date = 0L,
        )
        val text = reportText(r, TestTexts)
        assertTrue(text.contains("Farol checked github.com: Good (100/100)"))
        assertTrue(text.contains("Target: github.com (domain)"))
        assertTrue(text.contains("Score: 100/100"))
        assertTrue(text.contains("- Fake email protection: Good"))
        assertTrue(text.contains("- Domain age: Unavailable"))
        assertTrue(text.contains("A high score does not guarantee that a site is legitimate."))
        assertTrue(text, text.endsWith("Non-intrusive analysis: no port scanning."))
    }

    /** An IP address has a single check with a weight: "1 of 1 checks" was wrong. */
    @Test
    fun aSingleCheckIsNotAPlural() {
        val exposure = ExposureEvaluator(TestTexts).evaluate(emptyList(), emptyList())
        val ip = AnalysisResult("1.1.1.1", TargetType.IP, listOf(exposure), 100, 0L)
        assertTrue(reportText(ip, TestTexts).contains("Based on 1 of 1 check\n"))
        val domain = ip.copy(checks = listOf(exposure, Checks.unavailable(TestTexts, CheckId.AGE, "no data")))
        assertTrue(reportText(domain, TestTexts).contains("Based on 1 of 2 checks\n"))
    }

    @Test
    fun noScore() {
        val r = AnalysisResult("8.8.8.8", TargetType.IP, emptyList(), null, 0L)
        assertTrue(reportText(r, TestTexts).contains("Score: not enough data"))
    }

    @Test
    fun aLowerLimitIsExplainedInWords() {
        val r = AnalysisResult(
            "github.com", TargetType.DOMAIN,
            listOf(
                emailEvaluator.evaluate("v=spf1 -all", "v=DMARC1; p=reject"),
                AgeEvaluator(TestTexts).sharedHost(),
                ExposureEvaluator(TestTexts).evaluate(emptyList(), emptyList()),
            ),
            score = 60, date = 0L,
        )
        assertTrue(reportText(r, TestTexts).contains("Score limited to 60 because anyone can publish a page on this hosting service."))
    }
}
