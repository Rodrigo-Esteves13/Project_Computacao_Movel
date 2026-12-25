package pt.ismai.farol.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.ismai.farol.domain.evaluators.CertificateEvaluator
import pt.ismai.farol.domain.evaluators.IpOwnerEvaluator
import pt.ismai.farol.domain.evaluators.EmailEvaluator
import pt.ismai.farol.domain.evaluators.ExposureEvaluator
import pt.ismai.farol.domain.evaluators.HeadersEvaluator
import pt.ismai.farol.domain.evaluators.AgeEvaluator
import pt.ismai.farol.domain.evaluators.RedirectEvaluator
import pt.ismai.farol.domain.evaluators.ReputationEvaluator
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.TestTexts

class ScoreCalculatorTest {
    private val ageEvaluator = AgeEvaluator(TestTexts)
    private val certificateEvaluator = CertificateEvaluator(TestTexts)
    private val emailEvaluator = EmailEvaluator(TestTexts)
    private val exposureEvaluator = ExposureEvaluator(TestTexts)
    private val headersEvaluator = HeadersEvaluator(TestTexts)
    private val ipOwnerEvaluator = IpOwnerEvaluator(TestTexts)

    private fun v(state: CheckState, points: Int, weight: Int) = Check("x", "x", state, "", "", points, weight)

    @Test
    fun emptyListReturnsNull() {
        assertNull(ScoreCalculator.calculate(emptyList()))
    }

    @Test
    fun onlyUnavailableOrZeroWeightReturnsNull() {
        val list = listOf(
            Checks.unavailable(TestTexts, CheckId.AGE, "no data"),
            ipOwnerEvaluator.evaluate("Google LLC", "US"),
        )
        assertNull(ScoreCalculator.calculate(list))
    }

    @Test
    fun everythingAtMaximumGives100() {
        val list = listOf(
            certificateEvaluator.evaluate(true, 90, "R3", null),
            ageEvaluator.evaluate(4000),
            headersEvaluator.evaluate(
                mapOf(
                    "strict-transport-security" to "max-age=31536000",
                    "content-security-policy" to "default-src 'self'",
                    "x-content-type-options" to "nosniff",
                    "x-frame-options" to "DENY",
                    "referrer-policy" to "no-referrer",
                ),
            ),
            emailEvaluator.evaluate("v=spf1 -all", "v=DMARC1; p=reject"),
            exposureEvaluator.evaluate(listOf(80, 443), emptyList()),
        )
        assertEquals(100, ScoreCalculator.calculate(list))
    }

    @Test
    fun everythingAtZeroGives0() {
        val list = listOf(
            certificateEvaluator.evaluate(false, null, null, null),
            ageEvaluator.evaluate(3),
            headersEvaluator.evaluate(emptyMap()),
            emailEvaluator.evaluate(null, null),
            exposureEvaluator.evaluate(listOf(22), listOf("CVE-2020-0001")),
        )
        assertEquals(0, ScoreCalculator.calculate(list))
    }

    @Test
    fun unavailableDoNotCountTowardWeights() {
        // 25 + 0 (age unavailable) + 20 + 20 + 15 => 80/80 = 100
        val list = listOf(
            v(CheckState.OK, 25, 25),
            Checks.unavailable(TestTexts, CheckId.HEADERS, "no data"),
            v(CheckState.OK, 20, 20),
            v(CheckState.OK, 20, 20),
            v(CheckState.OK, 15, 15),
        )
        assertEquals(100, ScoreCalculator.calculate(list))
    }

    @Test
    fun unavailableWithWeightSetIsAlsoIgnored() {
        val list = listOf(v(CheckState.OK, 10, 20), v(CheckState.UNAVAILABLE, 0, 25))
        assertEquals(50, ScoreCalculator.calculate(list))
    }

    @Test
    fun normalizesAndRounds() {
        // 15 / 25 = 60
        assertEquals(60, ScoreCalculator.calculate(listOf(v(CheckState.WARNING, 15, 25))))
        // (12 + 5) / (20 + 25) = 37.77 -> 38
        assertEquals(38, ScoreCalculator.calculate(listOf(v(CheckState.WARNING, 12, 20), v(CheckState.WARNING, 5, 25))))
        // 1 / 3 = 33.33 -> 33
        assertEquals(33, ScoreCalculator.calculate(listOf(v(CheckState.WARNING, 1, 3))))
        // 1 / 8 = 12.5 -> 13
        assertEquals(13, ScoreCalculator.calculate(listOf(v(CheckState.WARNING, 1, 8))))
    }

    private fun full(id: String, weight: Int) = Check(id, id, CheckState.OK, "", "", weight, weight)

    @Test
    fun invalidCertificateCapsAnOtherwisePerfectScore() {
        val list = listOf(
            certificateEvaluator.evaluate(false, null, null, null),
            full(CheckId.AGE, 20), full(CheckId.HEADERS, 20), full(CheckId.EMAIL, 20), full(CheckId.EXPOSURE, 15),
        )
        // raw = 75 / 100 = 75, capped at 40
        assertEquals(40, ScoreCalculator.calculate(list))
        assertEquals(CheckId.CERTIFICATE, ScoreCalculator.cap(list)?.checkId)
    }

    @Test
    fun knownVulnerabilitiesCapAt60() {
        val list = listOf(
            full(CheckId.CERTIFICATE, 25), full(CheckId.AGE, 20), full(CheckId.HEADERS, 20), full(CheckId.EMAIL, 20),
            exposureEvaluator.evaluate(listOf(443), listOf("CVE-2020-0001")),
        )
        // raw = 85 / 100 = 85, capped at 60
        assertEquals(60, ScoreCalculator.calculate(list))
    }

    @Test
    fun lowestCapWinsAndNoCapWhenNothingFails() {
        val both = listOf(
            certificateEvaluator.evaluate(false, null, null, null),
            exposureEvaluator.evaluate(listOf(443), listOf("CVE-2020-0001")),
            full(CheckId.AGE, 20), full(CheckId.HEADERS, 20), full(CheckId.EMAIL, 20),
        )
        assertEquals(40, ScoreCalculator.cap(both)?.limit)
        assertNull(ScoreCalculator.cap(listOf(full(CheckId.CERTIFICATE, 25))))
    }

    @Test
    fun noCapIsReportedWhenTheScoreIsAlreadyBelowTheLimit() {
        // raw = 20 / 45 = 44 is above 40, so the cap applies; raw = 0 / 65 is not.
        val above = listOf(certificateEvaluator.evaluate(false, null, null, null), full(CheckId.AGE, 20))
        assertEquals(40, ScoreCalculator.cap(above)?.limit)
        val below = listOf(
            certificateEvaluator.evaluate(false, null, null, null),
            Check(CheckId.AGE, "", CheckState.FAIL, "", "", 0, 20),
            Check(CheckId.EMAIL, "", CheckState.FAIL, "", "", 0, 20),
        )
        assertEquals(0, ScoreCalculator.calculate(below))
        assertNull(ScoreCalculator.cap(below))
    }

    @Test
    fun warningCertificateIsNotCapped() {
        val list = listOf(certificateEvaluator.evaluate(true, 3, null, null), full(CheckId.AGE, 20))
        assertNull(ScoreCalculator.cap(list))
    }

    @Test
    fun coverageCountsOnlyScoredChecks() {
        val list = listOf(
            full(CheckId.CERTIFICATE, 25),
            Checks.unavailable(TestTexts, CheckId.AGE, "no data"),
            ipOwnerEvaluator.evaluate("Google LLC", "US"),
        )
        assertEquals(ScoreCoverage(1, 2), ScoreCalculator.coverage(list))
    }

    @Test
    fun manyOpenPortsWithoutCveDoNotCapTheScore() {
        val list = listOf(
            full(CheckId.CERTIFICATE, 45),
            full(CheckId.AGE, 40),
            exposureEvaluator.evaluate(listOf(21, 23, 25, 53, 3306), emptyList()),
        )
        // 85 / 100 = 85: lower because of the lost points, but not held at 60
        assertEquals(85, ScoreCalculator.calculate(list))
        assertNull(ScoreCalculator.cap(list))
    }

    @Test
    fun ipWithExposureOnly() {
        val list = listOf(
            exposureEvaluator.evaluate(listOf(53, 443), emptyList()),
            ipOwnerEvaluator.evaluate("Google LLC", "US"),
        )
        // 12 / 15 = 80, but an address without a name is 60 at most
        assertEquals(60, ScoreCalculator.calculate(list))
    }

    private val others = listOf(full(CheckId.CERTIFICATE, 25), full(CheckId.HEADERS, 20), full(CheckId.EMAIL, 20))

    private fun limited(check: Check, reason: CapReason, limit: Int) {
        val list = others.filterNot { it.id == check.id } + check + full(CheckId.EXPOSURE, 15)
        assertEquals(reason, ScoreCalculator.cap(list)?.reason)
        assertEquals(limit, ScoreCalculator.calculate(list))
    }

    @Test
    fun cheapToFakePagesAreLimited() {
        limited(ageEvaluator.evaluate(1), CapReason.RECENT_DOMAIN, 60)
        limited(ageEvaluator.sharedHost(), CapReason.SHARED_HOST, 60)
        limited(certificateEvaluator.evaluate(true, 90, null, null, downgradedToHttp = true), CapReason.HTTP_DOWNGRADE, 60)
    }

    /** Many registries publish no date, and one may just be down: that says nothing against the site. */
    @Test
    fun anUnknownAgeDoesNotLimitTheScore() {
        val list = others + Checks.unavailable(TestTexts, CheckId.AGE, "no data") + full(CheckId.EXPOSURE, 15)
        assertNull(ScoreCalculator.cap(list))
        assertEquals(100, ScoreCalculator.calculate(list))
    }

    @Test
    fun oneOrTwoMaliciousEnginesLimitButSuspiciousOnesDoNot() {
        val reputation = ReputationEvaluator(TestTexts)
        limited(reputation.evaluate(2, 0), CapReason.FEW_ENGINES, 60)
        assertNull(ScoreCalculator.cap(others + reputation.evaluate(0, 4)))
    }

    @Test
    fun aFewEnginesAreNeverLimitedMoreThanTheUsersOwnReputationLimit() {
        val list = others + full(CheckId.EXPOSURE, 15) + ReputationEvaluator(TestTexts).evaluate(2, 0)
        fun limit(cap: Int) = ScoreCalculator.cap(list, ScoreSettings.RECOMMENDED.copy(capReputation = cap))?.limit
        assertEquals(60, limit(40))
        assertEquals(75, limit(75))
        assertNull(limit(100))
    }

    @Test
    fun anImitatedNameIsNeverGood() {
        val list = others + full(CheckId.AGE, 20)
        assertEquals(100, ScoreCalculator.calculate(list))
        assertEquals(79, ScoreCalculator.calculate(list, imitation = true))
        assertEquals(CapReason.IMITATION, ScoreCalculator.cap(list, imitation = true)?.reason)
    }

    @Test
    fun resultsSavedUnderOlderRulesKeepTheirExplanation() {
        val old = (others + ageEvaluator.evaluate(1)).map { it.copy(rulesVersion = 0) }
        assertNull(ScoreCalculator.cap(old, imitation = true))
    }

    @Test
    fun aShortenerHasNoScore() {
        val list = others + full(CheckId.AGE, 20) + RedirectEvaluator(TestTexts).shortener()
        assertNull(ScoreCalculator.calculate(list))
        assertNull(ScoreCalculator.cap(list))
    }

    @Test
    fun aDomainWithoutACertificateAnswerHasNoScoreHoweverMuchElseAnswered() {
        val list = listOf(
            Checks.unavailable(TestTexts, CheckId.CERTIFICATE, "no data"),
            full(CheckId.AGE, 20), full(CheckId.HEADERS, 20), full(CheckId.EMAIL, 20), full(CheckId.EXPOSURE, 15),
        )
        assertNull(ScoreCalculator.calculate(list))
    }

    @Test
    fun aDomainWithTwoAnswersHasNoScore() {
        assertNull(ScoreCalculator.calculate(listOf(full(CheckId.CERTIFICATE, 25), full(CheckId.AGE, 20))))
    }
}
