package pt.ismai.farol.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.data.repository.CACHE_MS
import pt.ismai.farol.data.repository.favoriteInfoFor
import pt.ismai.farol.data.repository.freshResult
import pt.ismai.farol.domain.ScoreCalculator
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.TargetType

class RepositoryRulesTest {
    private fun result(target: String, date: Long, score: Int?, state: CheckState = CheckState.OK, id: Long = date) =
        AnalysisResult(
            target = target,
            type = TargetType.DOMAIN,
            checks = listOf(Check(CheckId.EMAIL, "Email", state, "s", "d", 10, 20)),
            score = score,
            date = date,
            id = id,
        )

    @Test fun cache_returnsNewestResultInsideTenMinutes() {
        val all = listOf(result("a.com", 1_000, 50), result("a.com", 2_000, 80), result("b.com", 3_000, 10))
        assertEquals(80, freshResult(all, "a.com", 2_000 + CACHE_MS)?.score)
    }

    @Test fun cache_ignoresOldResults() {
        val all = listOf(result("a.com", 1_000, 50))
        assertNull(freshResult(all, "a.com", 1_000 + CACHE_MS + 1))
    }

    @Test fun cache_ignoresResultsWithNoRealData() {
        val all = listOf(result("a.com", 1_000, null, CheckState.UNAVAILABLE))
        assertNull(freshResult(all, "a.com", 1_001))
    }

    @Test fun cache_unknownTargetIsAMiss() {
        assertNull(freshResult(listOf(result("a.com", 1_000, 50)), "z.com", 1_001))
    }

    @Test fun favorite_withoutAnalysesHasNoScore() {
        val info = favoriteInfoFor("a.com", emptyList())
        assertNull(info.score)
        assertNull(info.lastAnalysisId)
        assertFalse(info.changed)
    }

    @Test fun favorite_keepsLastAndPreviousScore() {
        val all = listOf(result("a.com", 1_000, 50), result("a.com", 2_000, 80), result("b.com", 3_000, 5))
        val info = favoriteInfoFor("a.com", all)
        assertEquals(80, info.score)
        assertEquals(50, info.previousScore)
        assertEquals(2_000L, info.lastAnalysisId)
        assertTrue(info.changed)
    }

    @Test fun favorite_singleAnalysisIsNotAChange() {
        val info = favoriteInfoFor("a.com", listOf(result("a.com", 1_000, 50)))
        assertNull(info.previousScore)
        assertFalse(info.changed)
    }

    @Test fun favorite_namesTheCheckThatChanged() {
        val all = listOf(
            result("a.com", 1_000, 90, CheckState.OK),
            result("a.com", 2_000, 70, CheckState.WARNING),
        )
        assertEquals(listOf("Email"), favoriteInfoFor("a.com", all).changedChecks)
    }

    @Test fun favorite_noChangedChecksWhenStatesAreEqual() {
        val all = listOf(result("a.com", 1_000, 50), result("a.com", 2_000, 50))
        assertTrue(favoriteInfoFor("a.com", all).changedChecks.isEmpty())
        assertTrue(favoriteInfoFor("a.com", all.take(1)).changedChecks.isEmpty())
    }

    private fun withReputation(date: Long, score: Int, email: CheckState, reputation: CheckState) =
        result("a.com", date, score, email).let {
            val weight = if (reputation == CheckState.UNAVAILABLE) 0 else 15
            val second = Check(CheckId.REPUTATION, "Reputation", reputation, "s", "d", weight, weight)
            it.copy(checks = it.checks + second)
        }

    @Test fun favorite_aCheckThatStopsAnsweringIsNotAChange() {
        val lost = listOf(
            withReputation(1_000, 71, CheckState.WARNING, CheckState.OK),
            withReputation(2_000, 50, CheckState.WARNING, CheckState.UNAVAILABLE),
        )
        val info = favoriteInfoFor("a.com", lost)
        assertFalse(info.changed)
        assertTrue(info.changedChecks.isEmpty())
        val back = lost.map { it.copy(date = 3_000 - it.date) }
        assertFalse(favoriteInfoFor("a.com", back).changed)
    }

    @Test fun favorite_aRealChangeIsStillReportedWhenAnotherCheckStopsAnswering() {
        val all = listOf(
            withReputation(1_000, 71, CheckState.WARNING, CheckState.OK),
            withReputation(2_000, 100, CheckState.OK, CheckState.UNAVAILABLE),
        )
        val info = favoriteInfoFor("a.com", all)
        assertTrue(info.changed)
        assertEquals(listOf("Email"), info.changedChecks)
    }

    @Test fun favorite_sameScoreAndStatesIsNotAChange() {
        val all = listOf(result("a.com", 1_000, 50), result("a.com", 2_000, 50))
        assertFalse(favoriteInfoFor("a.com", all).changed)
    }

    @Test fun favorite_aWorseResultAfterAFailedCheckIsReported() {
        val all = listOf(
            withReputation(1_000, 100, CheckState.OK, CheckState.OK),
            withReputation(2_000, 100, CheckState.OK, CheckState.UNAVAILABLE),
            withReputation(3_000, 40, CheckState.OK, CheckState.FAIL),
        )
        val info = favoriteInfoFor("a.com", all)
        assertTrue(info.changed)
        assertEquals(listOf("Reputation"), info.changedChecks)
    }

    @Test fun favorite_resultsOfDifferentRulesAreNotCompared() {
        val all = listOf(
            result("a.com", 1_000, 90, CheckState.OK),
            result("a.com", 2_000, 70, CheckState.WARNING).copy(rulesVersion = 13),
        )
        val info = favoriteInfoFor("a.com", all)
        assertFalse(info.changed)
        assertNull(info.previousScore)
    }

    /** As saved by a real analysis: enough checks answered for a score, and the score they give. */
    private fun certificate(date: Long, state: CheckState, points: Int): AnalysisResult {
        val checks = listOf(Check(CheckId.CERTIFICATE, "Certificate", state, "s", "d", points, 25)) +
            listOf(CheckId.HEADERS to 20, CheckId.EMAIL to 20, CheckId.EXPOSURE to 15)
                .map { (id, weight) -> Check(id, id, CheckState.OK, "s", "d", weight, weight) }
        return AnalysisResult("a.com", TargetType.DOMAIN, checks, ScoreCalculator.calculate(checks), date, date)
    }

    @Test fun favorite_timePassingOrARenewalIsNotAChange() {
        val closer = listOf(certificate(1_000, CheckState.OK, 25), certificate(2_000, CheckState.WARNING, 15))
        assertFalse(favoriteInfoFor("a.com", closer).changed)
        val renewed = listOf(certificate(1_000, CheckState.WARNING, 15), certificate(2_000, CheckState.OK, 25))
        assertFalse(favoriteInfoFor("a.com", renewed).changed)
        val expired = listOf(certificate(1_000, CheckState.WARNING, 15), certificate(2_000, CheckState.FAIL, 0))
        assertTrue(favoriteInfoFor("a.com", expired).changed)
    }

    @Test fun favorite_aRedirectToAnotherPlaceIsReported() {
        fun redirecting(date: Long, host: String) = certificate(date, CheckState.OK, 25).let {
            it.copy(checks = it.checks + Check(CheckId.REDIRECT, "Redirect", CheckState.WARNING, host, "d"))
        }
        val info = favoriteInfoFor("a.com", listOf(redirecting(1_000, "brand.com"), redirecting(2_000, "scam.top")))
        assertTrue(info.changed)
        assertEquals(listOf("Redirect"), info.changedChecks)
    }

    @Test fun favorite_anotherLanguageOnThePhoneIsNotAChange() {
        fun redirecting(date: Long, summary: String) = certificate(date, CheckState.OK, 25).let {
            it.copy(checks = it.checks + Check(CheckId.REDIRECT, "Redirect", CheckState.WARNING, summary, "d"))
        }
        val before = redirecting(1_000, "Sends visitors to brand.com")
        assertFalse(favoriteInfoFor("a.com", listOf(before, redirecting(2_000, "Envia os visitantes para brand.com"))).changed)
        assertTrue(favoriteInfoFor("a.com", listOf(before, redirecting(2_000, "Envia os visitantes para scam.top"))).changed)
    }
}
