package pt.ismai.farol.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.ismai.farol.data.repository.GuestStore
import pt.ismai.farol.data.repository.InMemoryAnalysisStore
import pt.ismai.farol.data.repository.surplusOf
import pt.ismai.farol.domain.ANALYSES_PER_TARGET
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.TargetType

class GuestStoreTest {
    private val uid = MutableStateFlow<String?>(null)
    private val guest = InMemoryAnalysisStore()
    private val account = InMemoryAnalysisStore()
    private val store = GuestStore(uid, guest, account)

    private fun analysis(target: String, date: Long = 1L, id: Long = 0) =
        AnalysisResult(target, TargetType.DOMAIN, emptyList(), 90, date, id)

    private fun shown() = runBlocking { store.analyses.first().map { it.target } }

    @Test fun aGuestSeesTheirOwnAnalyses_andNoneReachesAnAccount() = runBlocking {
        store.save(analysis("guest.example"), store.owner())
        assertEquals(listOf("guest.example"), shown())
        assertEquals(emptyList<AnalysisResult>(), account.analyses.first())
        uid.value = "A"
        assertEquals(emptyList<String>(), shown())
    }

    @Test fun afterASignOut_theAccountsAnalysesAreNotShown() = runBlocking {
        uid.value = "A"
        store.save(analysis("mine.example"), store.owner())
        assertEquals(listOf("mine.example"), shown())
        uid.value = null
        assertEquals(emptyList<String>(), shown())
    }

    @Test fun anAnalysisStartedByAGuest_isDroppedIfSomebodySignsInMeanwhile() = runBlocking {
        val owner = store.owner()
        uid.value = "A"
        assertNull(store.save(analysis("guest.example"), owner))
        assertEquals(emptyList<String>(), shown())
        uid.value = null
        assertEquals(emptyList<String>(), shown())
    }

    @Test fun deletingOnlyTouchesWhatIsShown() = runBlocking {
        val id = store.save(analysis("guest.example"), null)!!
        account.save(analysis("mine.example"), "A")
        store.clear()
        assertEquals(emptyList<String>(), shown())
        uid.value = "A"
        assertEquals(listOf("mine.example"), shown())
        store.delete(id)
        assertEquals("same number, but in the account", emptyList<String>(), shown())
    }

    @Test fun onlyTheOldestOfTheSameAddressAreSurplus() {
        val many = (1L..ANALYSES_PER_TARGET + 2L).map { analysis("a.example", date = it, id = it) }
        val others = (100L..200L).map { analysis("b$it.example", date = 0, id = it) }
        assertEquals(setOf(1L, 2L), surplusOf(others + many.shuffled(), "a.example").toSet())
        assertEquals(emptyList<Long>(), surplusOf(many.drop(2), "a.example"))
    }
}
