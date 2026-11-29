package pt.ismai.farol.data

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.data.firestore.canWrite
import pt.ismai.farol.data.firestore.newAnalysisId
import pt.ismai.farol.work.mayNotify

/** A5: data of one account never lands in another one. */
class AccountIsolationTest {
    @Test fun onlyTheAccountThatStartedTheWorkMayWrite() {
        assertTrue(canWrite(signedIn = "A", owner = "A"))
        assertFalse("account changed", canWrite(signedIn = "B", owner = "A"))
        assertFalse("signed out", canWrite(signedIn = null, owner = "A"))
        assertFalse("nobody signed in", canWrite(signedIn = null, owner = null))
        assertFalse("account being deleted", canWrite(signedIn = "A", owner = "A", erasing = "A"))
    }

    @Test fun documentIds_keepTheDate_butTwoAnalysesInTheSameMillisecondDoNotCollide() {
        val date = 1_700_000_000_000L
        val first = newAnalysisId(date, Random(1))
        val second = newAnalysisId(date, Random(2))
        assertEquals(date, first / 1000)
        assertEquals(date, second / 1000)
        assertNotEquals(first, second)
        // Still a plain number, as the security rules and the routes expect.
        assertEquals(first, first.toString().toLong())
    }

    @Test fun theWorkerOnlyNotifiesTheAccountThatRanIt() {
        assertTrue(mayNotify(startUid = "A", currentUid = "A"))
        assertFalse(mayNotify(startUid = "A", currentUid = "B"))
        assertFalse(mayNotify(startUid = "A", currentUid = null))
    }
}
