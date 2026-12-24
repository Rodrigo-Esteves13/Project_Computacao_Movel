package pt.ismai.farol.domain.evaluators

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.TestTexts

class DnsSignalsEvaluatorTest {
    private val dnsSignalsEvaluator = DnsSignalsEvaluator(TestTexts)

    @Test fun everythingOnIsOk() {
        val check = dnsSignalsEvaluator.evaluate(dnssec = true, caa = true, ipv6 = true)
        assertEquals(CheckId.DNS_SIGNALS, check.id)
        assertEquals(CheckState.OK, check.state)
        assertEquals("For experts: DNSSEC on, CAA set, IPv6 yes", check.summary)
    }

    @Test fun neverCountsTowardTheScore() {
        val check = dnsSignalsEvaluator.evaluate(true, false, false)
        assertEquals(0, check.weight)
        assertEquals(0, check.points)
    }

    @Test fun oneOfDnssecOrCaaIsEnoughForOk() {
        assertEquals(CheckState.OK, dnsSignalsEvaluator.evaluate(true, false, false).state)
        assertEquals(CheckState.OK, dnsSignalsEvaluator.evaluate(false, true, false).state)
    }

    @Test fun neitherDnssecNorCaaIsAWarning_evenWithIpv6() {
        assertEquals(CheckState.WARNING, dnsSignalsEvaluator.evaluate(false, false, true).state)
    }

    @Test fun unknownSignalsAreLeftOut() {
        val check = dnsSignalsEvaluator.evaluate(dnssec = null, caa = true, ipv6 = null)
        assertEquals("For experts: CAA set", check.summary)
        assertTrue(!check.detail.contains("DNSSEC:"))
    }

    @Test fun nothingReadableIsUnavailable() {
        assertEquals(CheckState.UNAVAILABLE, dnsSignalsEvaluator.evaluate(null, null, null).state)
    }
}
