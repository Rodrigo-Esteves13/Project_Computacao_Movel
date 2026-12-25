package pt.ismai.farol.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.TestTexts
import pt.ismai.farol.domain.evaluators.AgeEvaluator
import pt.ismai.farol.domain.evaluators.CertificateEvaluator
import pt.ismai.farol.domain.evaluators.ExposureEvaluator
import pt.ismai.farol.domain.evaluators.ReputationEvaluator
import pt.ismai.farol.domain.model.CheckState

class ScoreRulesTest {
    private val recommended = ScoreSettings.RECOMMENDED
    private fun rules(vararg changes: Pair<ScoreRule, Int>) =
        changes.fold(ScoreRules.DEFAULT) { rules, (rule, value) -> rules.with(rule, value) }
    private fun settings(rules: ScoreRules) = recommended.copy(rules = rules)

    @Test fun theDefaultsAreValidAndLeaveTheSavedTextAsVersion12ReadsIt() {
        assertTrue(ScoreRules.DEFAULT.isValid)
        assertEquals("21.8,17.4,17.4,17.4,13.0,13.0,40,60,40,60", recommended.encode())
        assertFalse(recommended.isMoreLenient)
    }

    @Test fun everyRuleSurvivesSavingAtItsLimits() {
        ScoreRule.entries.forEach { rule ->
            listOf(rule.min, rule.max).map { settings(rules(rule to it)) }.filter { it.isValid }.forEach {
                assertEquals(rule.name, it, ScoreSettings.decode(it.encode()))
                assertEquals(rule.name, it, ScoreSettings.ofNumbers(it.toNumbers().toList()))
            }
        }
        val other = settings(ScoreRules(ports = emptySet(), limitsOn = false))
        assertEquals(other, ScoreSettings.decode(other.encode()))
        assertEquals(other, ScoreSettings.ofNumbers(other.toNumbers().toList()))
    }

    @Test fun brokenTextsAreRefused() {
        val text = settings(rules(ScoreRule.GOOD_FROM to 90)).encode()
        assertTrue(ScoreSettings.decode(text) != null)
        assertNull(ScoreSettings.decode("$text,1"))
        assertNull(ScoreSettings.decode(text.replace("22;80", "22;x")))
        assertNull(ScoreSettings.decode(text.replace("22;80", "0;80")))
        assertNull(ScoreSettings.decode(text.replace(",40,60,40,60,1,", ",40,60,40,60,2,")))
    }

    @Test fun rulesThatContradictEachOtherCannotBeSaved() {
        assertEquals(listOf(ScoreRule.WARNING_FROM), rules(ScoreRule.GOOD_FROM to 40).problems)
        assertEquals(listOf(ScoreRule.AGE_DAYS_MEDIUM), rules(ScoreRule.AGE_DAYS_OLD to 60).problems)
        assertEquals(listOf(ScoreRule.MIN_CHECKS), rules(ScoreRule.MIN_CHECKS to 0).problems)
        val noHeaders = rules(*(ScoreRule.HEADER_PARTS + ScoreRule.HEADER_HSTS_WEAK).map { it to 0 }.toTypedArray())
        assertEquals(listOf(ScoreRule.HEADER_HSTS), noHeaders.problems)
        assertFalse(settings(noHeaders).isValid)
        assertFalse(ScoreRules(ports = setOf(70_000)).isValid)
        assertFalse(ScoreRules(ports = ScoreRules.parsePorts("80, 99999999999")).isValid)
        assertEquals(setOf(22, 80), ScoreRules.parsePorts(" 80;22, 80"))
    }

    @Test fun certificateAndAgeFollowTheUsersDays() {
        val cert = CertificateEvaluator(TestTexts).evaluate(true, 40, null, null, rules = rules(ScoreRule.CERT_DAYS_SAFE to 60, ScoreRule.CERT_POINTS_MEDIUM to 9))
        assertEquals(9, cert.points)
        val own = rules(ScoreRule.AGE_DAYS_OLD to 730, ScoreRule.AGE_POINTS_MEDIUM to 7)
        val age = AgeEvaluator(TestTexts).evaluate(400, rules = own)
        assertEquals(7, age.points)
        assertTrue(age.detail, age.detail.contains("between 90 and 730 days"))
        assertTrue(AgeEvaluator(TestTexts).evaluate(400).detail.contains("more than a year"))
    }

    @Test fun portsFlawsAndEnginesFollowTheUser() {
        val exposure = ExposureEvaluator(TestTexts)
        assertEquals(12, exposure.evaluate(listOf(21, 80), emptyList()).points)
        val own = ScoreRules(ports = setOf(21, 80)).with(ScoreRule.PORT_PENALTY, 15).with(ScoreRule.CRITICAL_CVES, 3)
        assertEquals(15, exposure.evaluate(listOf(21, 80), emptyList(), own, own.ports).points)
        assertEquals(0, exposure.evaluate(listOf(22), emptyList(), own, own.ports).points)
        val twoFlaws = exposure.evaluate(listOf(80), listOf("CVE-1", "CVE-2"), own, own.ports)
        assertEquals(CheckState.WARNING to 15, twoFlaws.state to twoFlaws.points)
        assertEquals(CheckState.FAIL, exposure.evaluate(listOf(80), listOf("CVE-1", "CVE-2", "CVE-3"), own, own.ports).state)
        val reputation = ReputationEvaluator(TestTexts)
        assertEquals(CheckState.FAIL, reputation.evaluate(1, 0, rules(ScoreRule.REPUTATION_FEW_ENGINES to 0)).state)
        assertEquals(11, reputation.evaluate(4, 0, rules(ScoreRule.REPUTATION_FEW_ENGINES to 5, ScoreRule.REPUTATION_FEW to 11)).points)
    }
}
