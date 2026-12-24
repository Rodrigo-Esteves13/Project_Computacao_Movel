package pt.ismai.farol.data

import kotlin.random.Random
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.data.auth.uidsAfterCleanup
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.AuthUser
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

    /** The clean-ups made while the session takes [states], with [saved] left from before. */
    private fun cleanUps(saved: String?, vararg states: AuthSession): Pair<Int, String?> = runBlocking {
        var last = saved
        var cleaned = 0
        flowOf(*states).uidsAfterCleanup({ last }, { cleaned++ }, { last = it }).toList()
        cleaned to last
    }

    private fun signedIn(uid: String) = AuthSession.SignedIn(AuthUser(uid, null))

    @Test fun whatAnAccountLeftIsRemovedHoweverItsSessionEnded() {
        assertEquals("signed out", 1 to null, cleanUps("A", AuthSession.SignedOut))
        assertEquals("another account after the app was closed", 1 to "B", cleanUps("A", signedIn("B")))
        assertEquals("out and in again", 1 to "B", cleanUps(null, signedIn("A"), AuthSession.SignedOut, signedIn("B")))
    }

    @Test fun nothingIsRemovedAtStartUp_norForTheSameAccount() {
        assertEquals(0 to "A", cleanUps("A", AuthSession.Loading))
        assertEquals(0 to "A", cleanUps("A", AuthSession.Loading, signedIn("A")))
        assertEquals(0 to "A", cleanUps(null, AuthSession.SignedOut, signedIn("A")))
    }

    @Test fun whatAGuestLeftGoesWhenSomebodySignsIn_butNotAtEveryStart() = runBlocking {
        suspend fun arrivals(saved: String?, vararg states: AuthSession): Int {
            var last = saved
            var arrived = 0
            flowOf(*states).uidsAfterCleanup({ last }, { }, { last = it }, { arrived++ }).toList()
            return arrived
        }
        assertEquals(1, arrivals(null, AuthSession.SignedOut, signedIn("A")))
        assertEquals("out, used by a guest, in again", 1, arrivals("A", signedIn("A"), AuthSession.SignedOut, signedIn("A")))
        assertEquals(0, arrivals("A", AuthSession.Loading, signedIn("A")))
        assertEquals(0, arrivals(null, AuthSession.SignedOut))
    }

    @Test fun theWorkerOnlyNotifiesTheAccountThatRanIt() {
        assertTrue(mayNotify(startUid = "A", currentUid = "A"))
        assertFalse(mayNotify(startUid = "A", currentUid = "B"))
        assertFalse(mayNotify(startUid = "A", currentUid = null))
    }
}
