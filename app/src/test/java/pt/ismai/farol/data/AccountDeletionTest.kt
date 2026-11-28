package pt.ismai.farol.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.data.auth.isRecentSignIn
import pt.ismai.farol.data.firestore.SettingsSnapshots
import pt.ismai.farol.data.firestore.SettingsSnapshots.Answer

class AccountDeletionTest {
    private val minute = 60_000L

    @Test fun dataIsOnlyErasedRightAfterASignIn() {
        assertTrue(isRecentSignIn(lastSignInMs = 0, nowMs = 4 * minute))
        assertFalse(isRecentSignIn(lastSignInMs = 0, nowMs = 4 * minute + 1))
        assertFalse(isRecentSignIn(lastSignInMs = 0, nowMs = 24 * 60 * minute))
    }

    @Test fun aNewAccountWithoutSettingsIsReported() {
        val snapshots = SettingsSnapshots()
        assertEquals(Answer.Ignore, snapshots.read(exists = false, fromCache = true, data = emptyMap()))
        assertEquals(Answer.NewAccount, snapshots.read(exists = false, fromCache = false, data = emptyMap()))
    }

    @Test fun settingsDeletedWithTheAccountAreNotWrittenAgain() {
        val snapshots = SettingsSnapshots()
        assertTrue(snapshots.read(true, false, emptyMap()) is Answer.Saved)
        assertEquals(Answer.Ignore, snapshots.read(exists = false, fromCache = false, data = emptyMap()))
    }
}
