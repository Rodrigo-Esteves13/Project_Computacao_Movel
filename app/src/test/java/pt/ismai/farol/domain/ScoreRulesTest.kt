package pt.ismai.farol.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.R
import pt.ismai.farol.TestTexts
import pt.ismai.farol.data.repository.comparableScore
import pt.ismai.farol.data.repository.changedChecks
import pt.ismai.farol.data.repository.resultChanged
import pt.ismai.farol.domain.evaluators.AgeEvaluator
import pt.ismai.farol.domain.evaluators.CertificateEvaluator
import pt.ismai.farol.domain.evaluators.EmailEvaluator
import pt.ismai.farol.domain.evaluators.ExposureEvaluator
import pt.ismai.farol.domain.evaluators.HeadersEvaluator
import pt.ismai.farol.domain.evaluators.ReputationEvaluator
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.TargetType

class ScoreRulesTest {
    private val recommended = ScoreSettings.RECOMMENDED
    private fun rules(vararg changes: Pair<ScoreRule, Int>) =
        changes.fold(ScoreRules.DEFAULT) { rules, (rule, value) -> rules.with(rule, value) }
    private fun settings(rules: ScoreRules) = recommended.copy(rules = rules)

    /** A well configured site that several engines flag. */
    private fun flagged(malicious: Int = 5, rules: ScoreRules = ScoreRules.DEFAULT) = listOf(
        CertificateEvaluator(TestTexts).evaluate(true, 90, null, null, rules = rules),
        AgeEvaluator(TestTexts).evaluate(4000, rules = rules),
        EmailEvaluator(TestTexts).evaluate("v=spf1 -all", "v=DMARC1; p=reject", rules = rules),
        ExposureEvaluator(TestTexts).evaluate(listOf(80, 443), emptyList(), rules),
        ReputationEvaluator(TestTexts).evaluate(malicious, 0, rules),
    )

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

    @Test fun withoutLimitsASeriousResultNoLongerHoldsTheScoreButFarolStillWarns() {
        val checks = flagged()
        val off = settings(ScoreRules(limitsOn = false))
        assertEquals(40, ScoreCalculator.calculate(checks))
        val score = ScoreCalculator.calculate(checks, off)!!
        assertTrue(score >= Verdict.GOOD_FROM)
        assertNull(ScoreCalculator.cap(checks, off))
        assertTrue(off.isMoreLenient)

        val reference = ScoreCalculator.reference(checks, off, imitation = false)
        assertEquals(40, reference)
        val levels = off.rules.levels
        assertEquals(R.string.verdict_warning, levels.text(score, false, reference))
        assertFalse(levels.isGood(score, false, reference))
        assertTrue(levels.needsConfirmation(score, reference))
        assertNull(ScoreCalculator.reference(checks, null, imitation = false))
    }

    @Test fun theUserSetsEveryLimit() {
        val few = flagged(malicious = 1)
        assertEquals(60, ScoreCalculator.calculate(few))
        assertEquals(45, ScoreCalculator.calculate(few, settings(rules(ScoreRule.CAP_FEW_ENGINES to 45))))
        val recent = flagged(0).map { if (it.id == CheckId.AGE) AgeEvaluator(TestTexts).evaluate(3) else it }
        assertEquals(60, ScoreCalculator.calculate(recent))
        assertEquals(30, ScoreCalculator.calculate(recent, settings(rules(ScoreRule.CAP_RECENT to 30))))
        assertEquals(10, ScoreCalculator.calculate(flagged(0), settings(rules(ScoreRule.CAP_IMITATION to 10)), imitation = true))
    }

    @Test fun anImitatedNameNeverReachesTheUsersOwnGood() {
        assertEquals(79, ScoreCalculator.calculate(flagged(0), null, imitation = true))
        assertEquals(69, ScoreCalculator.calculate(flagged(0), settings(rules(ScoreRule.GOOD_FROM to 70)), imitation = true))
        assertEquals(100, ScoreCalculator.calculate(flagged(0), settings(rules(ScoreRule.CAP_IMITATION to 100)), imitation = true))
    }

    @Test fun theUserSetsTheLevelsAndHowManyChecksAreEnough() {
        val levels = rules(ScoreRule.GOOD_FROM to 95, ScoreRule.WARNING_FROM to 70).levels
        assertEquals(CheckState.OK, levels.state(95))
        assertEquals(CheckState.WARNING, levels.state(94))
        assertEquals(CheckState.FAIL, levels.state(69))
        assertEquals(R.string.verdict_critical, levels.text(69, false))
        // A site critical for Farol still asks, even if the user no longer calls it critical.
        assertTrue(rules(ScoreRule.WARNING_FROM to 0).levels.needsConfirmation(20, 20))
        val two = flagged(0).take(2)
        assertNull(ScoreCalculator.calculate(two))
        assertEquals(100, ScoreCalculator.calculate(two, settings(rules(ScoreRule.MIN_CHECKS to 2))))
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

    @Test fun headersAndEmailWeighTheSameWhateverTheirPointsAddUpTo() {
        val own = rules(ScoreRule.HEADER_CSP to 20)
        val headers = HeadersEvaluator(TestTexts).evaluate(mapOf("content-security-policy" to "default-src 'self'"), own)
        assertEquals(20, headers.points)
        assertEquals(35, headers.weight)
        // Half of the weight (certificate 25, headers 20) with full certificate points.
        val certificate = Check(CheckId.CERTIFICATE, "", CheckState.OK, "", "", 25, 25)
        val half = headers.copy(points = 0)
        assertEquals(56, ScoreCalculator.cappedScore(listOf(certificate, half), settings(own)))
        val email = EmailEvaluator(TestTexts).evaluate("v=spf1 -all", null, rules = rules(ScoreRule.EMAIL_SPF to 14))
        assertEquals(14 to 26, email.points to email.weight)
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

    @Test fun suspiciousIsNotTakenForMaliciousWhenBothAreWorthTheSame() {
        val own = rules(ScoreRule.REPUTATION_SUSPICIOUS to 3)
        val checks = flagged(0, own).dropLast(1) + ReputationEvaluator(TestTexts).evaluate(0, 2, own)
        assertNull(ScoreCalculator.cap(checks, settings(own)))
    }

    @Test fun changingTheRulesIsNotAChangeOfTheSite() {
        fun result(rules: ScoreRules): AnalysisResult {
            val checks = flagged(1, rules)
            val own = settings(rules).takeUnless { rules == ScoreRules.DEFAULT }
            return AnalysisResult("a.com", TargetType.DOMAIN, checks, ScoreCalculator.calculate(checks, own), 1, 1, own?.encode(), 12)
        }
        val before = result(ScoreRules.DEFAULT)
        val stricter = result(rules(ScoreRule.REPUTATION_FEW_ENGINES to 0))
        assertNotEquals(before.score, stricter.score)
        assertFalse(resultChanged(before, stricter))
        assertTrue(changedChecks(before, stricter).isEmpty())
        assertNull(comparableScore(before, stricter))
        // Only the limits differ: the old score can be worked out again.
        val limits = result(rules(ScoreRule.CAP_FEW_ENGINES to 45))
        assertEquals(45, comparableScore(before, limits))
        assertFalse(resultChanged(before, limits))
    }

    @Test fun aWellConfiguredScamOnARecentDomainIsNotGood() {
        fun site(days: Long?) = flagged(0).map { if (it.id == CheckId.AGE) AgeEvaluator(TestTexts).evaluate(days) else it }
        assertEquals(79, ScoreCalculator.calculate(site(40)))
        assertEquals(CapReason.YOUNG_DOMAIN, ScoreCalculator.cap(site(40))?.reason)
        assertEquals(100, ScoreCalculator.calculate(site(366)))
        // The date is often not published: off unless the user wants it.
        assertEquals(100, ScoreCalculator.calculate(site(null)))
        assertEquals(70, ScoreCalculator.calculate(site(null), settings(rules(ScoreRule.CAP_AGE_UNKNOWN to 70))))
        // Results saved by 1.2 keep the score they had.
        val saved = site(40).map { it.copy(rulesVersion = ScoreWeights.LIMITS_1_2) }
        assertTrue(ScoreCalculator.calculate(saved)!! > 79)
        assertEquals(60, ScoreCalculator.calculate(site(3).map { it.copy(rulesVersion = ScoreWeights.LIMITS_1_2) }))
    }

    @Test fun aBareIpAddressIsNeverGood() {
        val owner = pt.ismai.farol.domain.evaluators.IpOwnerEvaluator(TestTexts).evaluate("Someone", null)
        val checks = listOf(ExposureEvaluator(TestTexts).evaluate(listOf(80, 443), emptyList()), owner)
        assertEquals(60, ScoreCalculator.calculate(checks))
        assertEquals(CapReason.IP_ADDRESS, ScoreCalculator.cap(checks)?.reason)
    }

    @Test fun weakSettingsAloneAreNotCritical() {
        fun company(vararg other: Check) = listOf(
            CertificateEvaluator(TestTexts).evaluate(true, 90, null, null),
            AgeEvaluator(TestTexts).evaluate(3650),
            HeadersEvaluator(TestTexts).evaluate(emptyMap()),
            EmailEvaluator(TestTexts).evaluate(null, null),
        ) + other
        val ports = ExposureEvaluator(TestTexts).evaluate(listOf(21, 25, 110, 143, 3306), emptyList())
        assertEquals(50, ScoreCalculator.calculate(company(ports)))
        assertEquals(50, ScoreCalculator.raisedTo(company(ports)))
        assertEquals(45, ScoreCalculator.calculate(company(ports), settings(rules(ScoreRule.FLOOR to 0))))
        val flaws = ExposureEvaluator(TestTexts).evaluate(listOf(80), listOf("CVE-1"))
        assertEquals(50, ScoreCalculator.calculate(company(flaws)))
        // With any sign of a scam the score is what the checks give.
        assertNull(ScoreCalculator.raisedTo(company(ports), imitation = true))
        assertNull(ScoreCalculator.raisedTo(company(ports, ReputationEvaluator(TestTexts).evaluate(0, 1))))
        assertNull(ScoreCalculator.raisedTo(company(ports).map { if (it.id == CheckId.AGE) AgeEvaluator(TestTexts).evaluate(40) else it }))
        assertNull(ScoreCalculator.raisedTo(flagged(0)))
        // Nor when nobody knows how old the domain is.
        assertNull(ScoreCalculator.raisedTo(company(ports).map { if (it.id == CheckId.AGE) AgeEvaluator(TestTexts).evaluate(null) else it }))
    }

    @Test fun aLowerGoodNeverHidesWhatFarolWouldNotCallGood() {
        val free = ScoreSettings.NO_LIMITS
        val scam = flagged(0, free.rules).map { if (it.id == CheckId.AGE) AgeEvaluator(TestTexts).evaluate(40, rules = free.rules) else it }
        val score = ScoreCalculator.calculate(scam, free)!!
        val levels = free.rules.levels
        assertEquals(CheckState.OK, levels.state(score))
        listOf(79, 70).forEach {
            assertFalse(levels.isGood(score, false, it))
            assertEquals(R.string.verdict_warning, levels.text(score, false, it))
        }
        // The same for a score saved with the recommended settings, which has no reference.
        assertFalse(levels.isGood(79, false, null))
        assertTrue(levels.isGood(80, false, null))
        // A stricter level of the user still counts.
        assertFalse(ScoreSettings.STRICT.rules.levels.isGood(85, false, 100))
    }

    @Test fun eachProfileChangesEveryPartAndSurvivesSaving() {
        val profiles = listOf(ScoreSettings.TECHNICAL, ScoreSettings.SIMPLE, ScoreSettings.STRICT, ScoreSettings.NO_LIMITS)
        profiles.forEach {
            assertEquals(it, ScoreSettings.decode(it.encode()))
            assertNotEquals(recommended.caps, it.caps)
            assertNotEquals(ScoreRules.DEFAULT.levels, it.rules.levels)
            assertFalse(it.rules.sameEvaluation(ScoreRules.DEFAULT))
        }
        // Only one of them can make a site look better than Farol recommends, and it says so.
        assertEquals(listOf(ScoreSettings.NO_LIMITS), profiles.filter { it.isMoreLenient })
    }

    @Test fun whatTheProfilesSayAboutThemselvesIsTrue() {
        fun score(profile: ScoreSettings, ageDays: Long, malicious: Int): Int {
            val rules = profile.rules
            val checks = flagged(malicious, rules).map {
                if (it.id == CheckId.AGE) AgeEvaluator(TestTexts).evaluate(ageDays, rules = rules) else it
            }
            return ScoreCalculator.calculate(checks, profile)!!
        }
        val simple = ScoreSettings.SIMPLE
        assertEquals(CheckState.OK, simple.rules.levels.state(score(simple, 4000, 0)))
        assertEquals(CheckState.WARNING, simple.rules.levels.state(score(simple, 120, 0)))
        assertEquals(CheckState.FAIL, simple.rules.levels.state(score(simple, 4000, 1)))
        val strict = ScoreSettings.STRICT
        assertEquals(CheckState.OK, strict.rules.levels.state(score(strict, 4000, 0)))
        assertEquals(CheckState.FAIL, strict.rules.levels.state(score(strict, 60, 0)))
        val free = ScoreSettings.NO_LIMITS
        assertEquals(CheckState.OK, free.rules.levels.state(score(free, 4000, 9)))
        assertTrue(score(strict, 400, 0) < score(recommended, 400, 0))
    }

    @Test fun theReportSaysWhatFarolWouldGive() {
        val off = settings(ScoreRules(limitsOn = false))
        val checks = flagged()
        val r = AnalysisResult("a.com", TargetType.DOMAIN, checks, ScoreCalculator.calculate(checks, off), 1, 1, off.encode())
        val text = reportText(r, TestTexts, off.rules.levels)
        assertTrue(text, text.contains("With Farol's settings it would be 40."))
        assertFalse(text, text.contains("No warning signs found"))
    }
}
