package pt.ismai.farol.domain.evaluators

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.TestTexts

/** Behaviour reported by the audit. The ID of each finding is in the test name. */
class AuditEvaluatorsTest {
    private val emailEvaluator = EmailEvaluator(TestTexts)
    private val headersEvaluator = HeadersEvaluator(TestTexts)

    private fun headerPoints(name: String, value: String): Int =
        headersEvaluator.evaluate(mapOf(name to value)).points

    private fun cspPoints(value: String): Int = headerPoints("content-security-policy", value)

    @Test
    fun m4_uselessHeaderValuesScoreNothing() {
        val v = headersEvaluator.evaluate(
            mapOf(
                "content-security-policy" to "default-src *; frame-ancestors *",
                "x-content-type-options" to "garbage",
                "x-frame-options" to "ALLOWALL",
                "referrer-policy" to "unsafe-url",
            ),
        )
        assertEquals(0, v.points)
        assertEquals("0 of 5 protections active", v.summary)
        assertTrue(v.detail.contains("Missing or ineffective:"))
    }

    @Test
    fun m4_cspCountsOnlyWhenItRestrictsScripts() {
        assertEquals(0, cspPoints("upgrade-insecure-requests"))
        assertEquals(0, cspPoints("default-src 'self'; script-src https:"))
        assertEquals(5, cspPoints("default-src *; script-src 'self'"))
        assertEquals(5, cspPoints("script-src 'nonce-abc' 'strict-dynamic' https:"))
        // two policies joined by the HTTP client: one restrictive policy is enough
        assertEquals(5, cspPoints("upgrade-insecure-requests, default-src 'self'"))
    }

    @Test
    fun m4_contentTypeOptionsMustBeNosniff() {
        assertEquals(0, headerPoints("x-content-type-options", "sniff, nosniff"))
        assertEquals(3, headerPoints("x-content-type-options", "nosniff, nosniff"))
    }

    @Test
    fun m4_frameAncestorsReplacesFrameOptions() {
        val open = headersEvaluator.evaluate(
            mapOf("content-security-policy" to "frame-ancestors https:", "x-frame-options" to "DENY"),
        )
        assertEquals(0, open.points)
        assertEquals(3, cspPoints("frame-ancestors 'self'"))
        assertEquals(3, headerPoints("x-frame-options", "SAMEORIGIN"))
        assertEquals(0, headerPoints("x-frame-options", "ALLOW-FROM https://example.com"))
    }

    @Test
    fun m4_lastRecognizedReferrerPolicyWins() {
        assertEquals(0, headerPoints("referrer-policy", "no-referrer, unsafe-url"))
        assertEquals(0, headerPoints("referrer-policy", "no-referrer-when-downgrade"))
        assertEquals(3, headerPoints("referrer-policy", "unsafe-url, strict-origin-when-cross-origin, garbage"))
    }

    @Test
    fun m4_hstsWithoutAReadableMaxAgeScoresNothing() {
        assertEquals(0, headerPoints("strict-transport-security", "includeSubDomains"))
        assertEquals(0, headerPoints("strict-transport-security", "max-age=abc"))
    }

    @Test
    fun m5_spfWithoutAllOrRedirectIsNeutral() {
        val v = emailEvaluator.evaluate("v=spf1 include:_spf.example.com", null)
        assertEquals(4, v.points)
        assertTrue(v.detail.contains("no all or redirect"))
    }

    @Test
    fun m5_dmarcTagsMayHaveSpacesAroundTheEqualsSign() {
        assertEquals(12, emailEvaluator.evaluate(null, "v = DMARC1; p = reject").points)
        assertEquals(9, emailEvaluator.evaluate(null, "v=DMARC1; p =reject; pct = 50").points)
        assertEquals(12, emailEvaluator.evaluate(null, "v=DMARC1; p=none; SP = Reject", true).points)
    }
}
