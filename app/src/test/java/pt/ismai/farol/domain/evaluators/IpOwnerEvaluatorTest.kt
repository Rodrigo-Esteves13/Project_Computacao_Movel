package pt.ismai.farol.domain.evaluators

import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.TestTexts

class IpOwnerEvaluatorTest {
    private val ipOwnerEvaluator = IpOwnerEvaluator(TestTexts)

    @Test
    fun withNameIsOkWithoutWeight() {
        val v = ipOwnerEvaluator.evaluate("Google LLC", "US")
        assertEquals(CheckId.IP_OWNER, v.id)
        assertEquals(CheckState.OK, v.state)
        assertEquals("Google LLC (US)", v.summary)
        assertEquals(0, v.weight)
        assertEquals(0, v.points)
    }

    @Test
    fun noCountry() {
        assertEquals("Cloudflare", ipOwnerEvaluator.evaluate("Cloudflare", null).summary)
    }

    @Test
    fun noNameIsUnavailable() {
        assertEquals(CheckState.UNAVAILABLE, ipOwnerEvaluator.evaluate(null, "PT").state)
        assertEquals(CheckState.UNAVAILABLE, ipOwnerEvaluator.evaluate("  ", null).state)
    }
}
