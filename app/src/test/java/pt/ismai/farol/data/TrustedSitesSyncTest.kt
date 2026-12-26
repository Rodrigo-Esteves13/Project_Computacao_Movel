package pt.ismai.farol.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pt.ismai.farol.data.repository.RemoteSettings
import pt.ismai.farol.data.repository.SettingsRepositoryImpl
import pt.ismai.farol.data.repository.SyncedSettings
import pt.ismai.farol.domain.TrustedSite

/** The trusted sites belong to the account: they go up with each change and come down on every phone. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrustedSitesSyncTest {
    @get:Rule val folder = TemporaryFolder()

    private class Account : RemoteSettings {
        val copies = MutableSharedFlow<SyncedSettings?>()
        val saved = mutableListOf<SyncedSettings>()
        override fun observe(): Flow<SyncedSettings?> = copies
        override suspend fun save(settings: SyncedSettings) {
            saved += settings
        }
    }

    private val account = Account()
    private val github = TrustedSite("github.com", withSubdomains = true)
    private val umaia = TrustedSite("umaia.pt")

    private fun test(body: suspend TestScope.(SettingsRepositoryImpl) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "settings.preferences_pb")
        val phone = SettingsRepositoryImpl(PreferenceDataStoreFactory.create(scope = backgroundScope) { file }, account)
        backgroundScope.launch { phone.sync() }
        body(phone)
    }

    @Test fun eachChange_goesToTheAccount() = test { phone ->
        phone.trust(umaia)
        phone.trust(github)
        phone.trust(umaia.copy(withSubdomains = true))
        phone.stopTrusting("umaia.pt")
        phone.stopTrusting("github.com")
        assertEquals(
            listOf(listOf(umaia), listOf(umaia, github), listOf(github, umaia.copy(withSubdomains = true)), listOf(github), emptyList()),
            account.saved.map { it.trusted },
        )
    }

    @Test fun theListOfTheAccount_replacesTheOneOnThePhone() = test { phone ->
        phone.trust(umaia)
        account.copies.emit(SyncedSettings(null, null, trusted = listOf(github)))
        assertEquals(listOf(github), phone.trustedSites.first())
        account.copies.emit(SyncedSettings(null, null, trusted = emptyList()))
        assertEquals(emptyList<TrustedSite>(), phone.trustedSites.first())
    }

    @Test fun forgettingOnThePhone_leavesTheAccountAsItWas() = test { phone ->
        phone.trust(github)
        account.saved.clear()
        phone.forgetTrustedSites()
        assertEquals(emptyList<TrustedSite>(), phone.trustedSites.first())
        assertEquals(emptyList<SyncedSettings>(), account.saved)
    }

    @Test fun aFullList_takesNoMore() = test { phone ->
        val long = List(60) { TrustedSite("a".repeat(60) + ".b" + it.toString().padStart(3, '0') + "c".repeat(55) + "." + "d".repeat(60) + ".pt") }
        val taken = long.takeWhile { phone.trust(it) }
        assertFalse(taken.size == long.size)
        assertEquals(taken.size, phone.trustedSites.first().size)
    }
}
