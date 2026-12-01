package pt.ismai.farol.domain.evaluators

import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.TestTexts

class AgeEvaluatorTest {
    private val ageEvaluator = AgeEvaluator(TestTexts)

    private fun verify(days: Long, state: CheckState, points: Int) {
        val v = ageEvaluator.evaluate(days)
        assertEquals(CheckId.AGE, v.id)
        assertEquals(ScoreWeights.DOMAIN_AGE, v.weight)
        assertEquals("days=$days", state, v.state)
        assertEquals("days=$days", points, v.points)
    }

    @Test
    fun expiry_isInformativeOnly() {
        val plain = ageEvaluator.evaluate(400)
        val soon = ageEvaluator.evaluate(400, daysToExpiry = 10)
        assertEquals(plain.points, soon.points)
        assertEquals(plain.state, soon.state)
        assertEquals(plain.summary, soon.summary)
        assert(soon.detail.contains("expires in 10 days"))
        assert(ageEvaluator.evaluate(400, -5).detail.contains("expired 5 days ago"))
        assert(ageEvaluator.evaluate(400, 400).detail.contains("runs for another"))
        assertEquals(plain.detail, ageEvaluator.evaluate(400, null).detail)
    }

    @Test
    fun thresholds() {
        verify(366, CheckState.OK, 20)
        verify(365, CheckState.WARNING, 12)
        verify(90, CheckState.WARNING, 12)
        verify(89, CheckState.WARNING, 6)
        verify(30, CheckState.WARNING, 6)
        verify(29, CheckState.FAIL, 0)
        verify(0, CheckState.FAIL, 0)
    }

    @Test
    fun noDateIsUnavailable() {
        val v = ageEvaluator.evaluate(null)
        assertEquals(CheckState.UNAVAILABLE, v.state)
        assertEquals(0, v.weight)
        assertEquals(0, v.points)
        assertEquals("Domain age", v.title)
    }

    @Test
    fun readableSummary() {
        assertEquals("Registered 3 years ago", ageEvaluator.evaluate(1100).summary)
        assertEquals("Registered 1 month ago", ageEvaluator.evaluate(45).summary)
        assertEquals("Registered 12 months ago", ageEvaluator.evaluate(365).summary)
        assertEquals("Very recent: registered 1 day ago", ageEvaluator.evaluate(1).summary)
    }
}
