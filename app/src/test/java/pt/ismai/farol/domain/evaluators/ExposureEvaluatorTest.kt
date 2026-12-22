package pt.ismai.farol.domain.evaluators

import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.TestTexts

class ExposureEvaluatorTest {
    private val exposureEvaluator = ExposureEvaluator(TestTexts)

    private fun verify(ports: List<Int>, cves: List<String>, points: Int, state: CheckState) {
        val v = exposureEvaluator.evaluate(ports, cves)
        assertEquals(ScoreWeights.EXPOSURE, v.weight)
        assertEquals(points, v.points)
        assertEquals(state, v.state)
    }

    @Test
    fun noDataGives15() {
        verify(emptyList(), emptyList(), 15, CheckState.OK)
    }

    @Test
    fun webPortsOnlyGive15() {
        verify(listOf(80, 443), emptyList(), 15, CheckState.OK)
    }

    @Test
    fun sshIsAsNormalAsTheWebPorts() {
        verify(listOf(22, 80, 443), emptyList(), 15, CheckState.OK)
    }

    @Test
    fun eachExtraPortTakes3() {
        verify(listOf(23), emptyList(), 12, CheckState.WARNING)
        verify(listOf(53, 443), emptyList(), 12, CheckState.WARNING)
        verify(listOf(21, 22, 25, 80, 443), emptyList(), 9, CheckState.WARNING)
        verify(listOf(21, 23, 25, 110), emptyList(), 3, CheckState.WARNING)
    }

    @Test
    fun portsAloneStopAtZeroAndStayAWarning() {
        // FAIL means a known flaw (it caps the score and the screen says CVE), so open ports never give it.
        verify(listOf(21, 23, 25, 53, 110), emptyList(), 0, CheckState.WARNING)
        verify(listOf(21, 23, 25, 53, 110, 3306, 5432), emptyList(), 0, CheckState.WARNING)
    }

    @Test
    fun repeatedPortsCountOnce() {
        verify(listOf(23, 23), emptyList(), 12, CheckState.WARNING)
    }

    @Test
    fun anyCveGives0() {
        verify(listOf(443), listOf("CVE-2021-44228"), 0, CheckState.FAIL)
        verify(emptyList(), listOf("CVE-2021-44228"), 0, CheckState.FAIL)
    }

    @Test
    fun alternativeWebPortsAreNormalForASite() {
        verify(listOf(80, 443, 8080, 8443), emptyList(), 15, CheckState.OK)
    }
}
