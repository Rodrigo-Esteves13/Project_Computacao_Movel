package pt.ismai.farol.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.domain.ApiKeyRepository
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.DeletionState
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.screens.settings.SettingsViewModel
import pt.ismai.farol.work.DailyCheckJob
import pt.ismai.farol.data.firestore.SettingsSnapshots
import pt.ismai.farol.data.firestore.SettingsSnapshots.Answer

class AccountDeletionTest {
    private class DeletingAuth : AuthRepository {
        override val deletionState = MutableStateFlow(DeletionState(running = true))
        override val session: Flow<AuthSession> = flowOf(AuthSession.SignedOut)
        override suspend fun register(email: String, password: String) = Result.success(Unit)
        override suspend fun signIn(email: String, password: String) = Result.success(Unit)
        override fun signOut() = Unit
        override suspend fun resetPassword(email: String) = Result.success(Unit)
        override suspend fun deleteAccount(password: String) = Result.success(Unit)
        override fun dismissDeletionError() {
            deletionState.value = DeletionState()
        }
    }

    private object NoSettings : SettingsRepository {
        override val theme = flowOf(ThemePref.SYSTEM)
        override val timeoutSeconds = flowOf(10)
        override val dailyCheck = flowOf(false)
        override suspend fun setTheme(theme: ThemePref) = Unit
        override suspend fun setTimeout(seconds: Int) = Unit
        override suspend fun setDailyCheck(enabled: Boolean) = Unit
    }

    private object NoJob : DailyCheckJob {
        override fun enable() = Unit
        override fun disable() = Unit
    }

    private object NoKeys : ApiKeyRepository {
        override val virusTotalKey = flowOf("")
        override suspend fun setVirusTotalKey(key: String) = Unit
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun aNewSettingsScreenStillSeesTheDeletionAndItsError() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val auth = DeletingAuth()
            val vm = SettingsViewModel(NoSettings, auth, NoJob, NoKeys)
            assertTrue(vm.deleting.value)
            auth.deletionState.value = DeletionState(error = AuthError.DELETION_INCOMPLETE)
            assertFalse(vm.deleting.value)
            assertEquals(AuthError.DELETION_INCOMPLETE, vm.accountError.value)
            vm.dismissAccountError()
            assertNull(vm.accountError.value)
        } finally {
            Dispatchers.resetMain()
        }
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
