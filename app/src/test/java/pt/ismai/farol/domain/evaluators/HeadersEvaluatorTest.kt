package pt.ismai.farol.domain.evaluators

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.TestTexts

class HeadersEvaluatorTest {
    private val headersEvaluator = HeadersEvaluator(TestTexts)

    private val hsts = "strict-transport-security" to "max-age=63072000"
    private val csp = "content-security-policy" to "default-src 'self'"
    private val xcto = "x-content-type-options" to "nosniff"
    private val xfo = "x-frame-options" to "DENY"
    private val ref = "referrer-policy" to "no-referrer"

    @Test
    fun allPresentGives20Ok() {
        val v = headersEvaluator.evaluate(mapOf(hsts, csp, xcto, xfo, ref))
        assertEquals(20, v.points)
        assertEquals(ScoreWeights.HEADERS, v.weight)
        assertEquals(CheckState.OK, v.state)
    }

    @Test
    fun shortHstsLifetimeIsWeakAndGetsHalf() {
        val v = headersEvaluator.evaluate(mapOf("strict-transport-security" to "max-age=300", csp, xcto, xfo, ref))
        assertEquals(17, v.points)
        assertTrue(v.detail.contains("Present but weak"))
        assertEquals("5 of 5 protections active", v.summary)
    }

    @Test
    fun hstsWithMaxAgeZeroCountsAsMissing() {
        val v = headersEvaluator.evaluate(mapOf("strict-transport-security" to "max-age=0", csp, xcto, xfo, ref))
        assertEquals(14, v.points)
        assertEquals("4 of 5 protections active", v.summary)
        assertTrue(v.detail.contains("Missing"))
    }

    @Test
    fun hstsAtSixMonthsOrMoreIsFull() {
        val v = headersEvaluator.evaluate(mapOf("strict-transport-security" to "max-age=15552000; includeSubDomains", csp, xcto, xfo, ref))
        assertEquals(20, v.points)
        assertFalse(v.detail.contains("weak"))
    }

    @Test
    fun hstsWithoutAMaxAgeCountsAsMissing() {
        val v = headersEvaluator.evaluate(mapOf("strict-transport-security" to "includeSubDomains", csp, xcto, xfo, ref))
        assertEquals(14, v.points)
        assertEquals("4 of 5 protections active", v.summary)
    }

    @Test
    fun noneGives0ButOnlyWarns() {
        val v = headersEvaluator.evaluate(emptyMap())
        assertEquals(0, v.points)
        assertEquals(CheckState.WARNING, v.state)
        assertTrue(v.detail.contains("Strict-Transport-Security"))
        assertTrue(v.detail.contains("Referrer-Policy"))
    }

    @Test
    fun threshold16IsOk() {
        // 16 is not reachable: the neighbours are 15 (WARNING) and 17 (OK).
        // frame-ancestors in the CSP counts as X-Frame-Options: 6 + 5 + 3 + 3 = 17
        val v = headersEvaluator.evaluate(
            mapOf(hsts, "content-security-policy" to "default-src 'self'; frame-ancestors 'none'", xcto),
        )
        assertEquals(17, v.points)
        assertEquals(CheckState.OK, v.state)
        assertFalse(v.detail.contains("X-Frame-Options:"))
        assertTrue(v.detail.contains("Referrer-Policy"))
        // without CSP: 6 + 3 + 3 + 3 = 15
        val fifteen = headersEvaluator.evaluate(mapOf(hsts, xcto, xfo, ref))
        assertEquals(15, fifteen.points)
        assertEquals(CheckState.WARNING, fifteen.state)
    }

    @Test
    fun below16IsAWarning() {
        val eight = headersEvaluator.evaluate(mapOf(csp, xcto))
        assertEquals(8, eight.points)
        assertEquals(CheckState.WARNING, eight.state)
        val six = headersEvaluator.evaluate(mapOf(hsts))
        assertEquals(6, six.points)
        assertEquals(CheckState.WARNING, six.state)
    }

    @Test
    fun emptyValueDoesNotCount() {
        assertEquals(0, headersEvaluator.evaluate(mapOf("strict-transport-security" to " ")).points)
    }

    @Test
    fun aCspThatLetsInjectedScriptsRunEarnsNothing() {
        fun points(csp: String) = HeadersEvaluator(TestTexts).evaluate(mapOf("content-security-policy" to csp)).points
        assertEquals(0, points("script-src 'self' 'unsafe-inline'"))
        assertEquals(0, points("default-src https://*"))
        assertEquals(5, points("script-src 'nonce-abc' 'unsafe-inline'"))
    }
}
