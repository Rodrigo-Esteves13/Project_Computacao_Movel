package pt.ismai.farol.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState

class ScoreSettingsTest {
    private fun check(id: String, points: Int, weight: Int, state: CheckState = CheckState.OK) =
        Check(id, id, state, "", "", points, weight)

    private val checks = listOf(
        check(CheckId.CERTIFICATE, 25, 25),
        check(CheckId.HEADERS, 0, 20, CheckState.WARNING),
        check(CheckId.AGE, 20, 20),
    )

    @Test
    fun presetsAreValid() {
        listOf(ScoreSettings.RECOMMENDED, ScoreSettings.TECHNICAL, ScoreSettings.SIMPLE, ScoreSettings.STRICT, ScoreSettings.NO_LIMITS)
            .forEach { assertTrue(it.isValid) }
    }

    @Test
    fun recommendedScoresAsBefore() {
        assertEquals(ScoreCalculator.calculate(checks), ScoreCalculator.calculate(checks, ScoreSettings.RECOMMENDED))
    }

    @Test
    fun customWeightsChangeTheAverage() {
        val settings = ScoreSettings(600, 0, 400, 0, 0, 0)
        assertEquals(60, ScoreCalculator.calculate(checks, settings))
    }

    @Test
    fun onlyZeroWeightedChecksGiveNoScore() {
        assertNull(ScoreCalculator.calculate(checks, ScoreSettings(0, 0, 0, 0, 0, 1000)))
    }

    @Test
    fun capsFollowTheUser() {
        val failed = listOf(
            check(CheckId.CERTIFICATE, 0, 25, CheckState.FAIL),
            check(CheckId.HEADERS, 20, 20),
            check(CheckId.AGE, 20, 20),
        )
        val noWeight = ScoreSettings(0, 500, 500, 0, 0, 0)
        assertEquals(40, ScoreCalculator.calculate(failed, noWeight))
        assertEquals(100, ScoreCalculator.calculate(failed, noWeight.copy(capCertificate = 100)))
    }

    @Test
    fun rebalanceKeepsTheMovedSliderAndReaches100() {
        val moved = ScoreSettings.RECOMMENDED.withWeight(CheckId.REPUTATION, 505)
        val fixed = moved.rebalanced(keep = CheckId.REPUTATION)
        assertEquals(505, fixed.reputation)
        assertEquals(1000, fixed.total)
        assertTrue(fixed.isValid)
        assertEquals(1000, ScoreSettings(0, 0, 0, 0, 0, 300).rebalanced(CheckId.REPUTATION).total)
        assertEquals(1000, ScoreSettings(900, 900, 900, 900, 900, 900).rebalanced().total)
    }

    @Test
    fun encodedSettingsAreReadBackAndBadOnesRefused() {
        val s = ScoreSettings.TECHNICAL.copy(capExposure = 100)
        assertEquals(s, ScoreSettings.decode(s.encode()))
        assertNull(ScoreSettings.decode(null))
        assertNull(ScoreSettings.decode("1,2,3"))
        assertNull(ScoreSettings.decode("50,50,50,0,0,0,40,60,40,60"))
        assertNull(ScoreSettings.decode("a,18,17,17,13,13,40,60,40,60"))
        assertNull(ScoreSettings.decode("21.75,17.4,17.4,17.4,13.0,13.0,40,60,40,60"))
        assertNull(ScoreSettings.decode("21.8,17.4,17.4,17.4,13.0,13.0,40.5,60,40,60"))
    }

    @Test
    fun weightsHaveOneDecimalPlace() {
        assertEquals("21.8", ScoreSettings.format(218))
        assertEquals(217, ScoreSettings.parse("21,7"))
        assertEquals(210, ScoreSettings.parse("21."))
        assertNull(ScoreSettings.parse("21.75"))
        assertNull(ScoreSettings.parse("-1"))
    }
}
