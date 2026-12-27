package pt.ismai.farol.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.data.firestore.deleteInBatches
import pt.ismai.farol.data.repository.surplusOf
import pt.ismai.farol.domain.ANALYSES_IN_HISTORY
import pt.ismai.farol.domain.ANALYSES_PER_TARGET
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.TargetType

/** Which analyses are deleted when the history is full, and how. */
class HistoryLimitTest {
    private fun analysis(id: Long, target: String = "site$id.example", date: Long = id) =
        AnalysisResult(target, TargetType.DOMAIN, emptyList(), 90, date, id)

    /** [count] analyses of different addresses: 1 is the oldest and the last one was just saved. */
    private fun history(count: Int) = (1L..count).map { analysis(it) }

    private fun surplus(all: List<AnalysisResult>, newest: AnalysisResult = all.last(), vararg favorites: String) =
        surplusOf(all.shuffled(), newest.target, newest.id, favorites.toList()).sorted()

    @Test fun upTo500NothingIsDeleted_andThenTheOldest() {
        assertEquals(emptyList<Long>(), surplus(history(ANALYSES_IN_HISTORY)))
        assertEquals(listOf(1L), surplus(history(ANALYSES_IN_HISTORY + 1)))
        assertEquals((1L..1_500L).toList(), surplus(history(ANALYSES_IN_HISTORY + 1_500)))
    }

    @Test fun onlyTheOldestOfTheSameAddressAreBeyondItsLimit() {
        val many = (1L..ANALYSES_PER_TARGET + 2L).map { analysis(it, "a.example") }
        val others = (100L..200L).map { analysis(it, date = 0) }
        assertEquals(listOf(1L, 2L), surplus(others + many))
        assertEquals(emptyList<Long>(), surplus(others + many.drop(2)))
    }

    @Test fun whatAnAddressHasTooMany_countsForTheTotal() {
        val many = (1_001L..1_000L + ANALYSES_PER_TARGET + 1).map { analysis(it, "a.example") }
        val all = history(ANALYSES_IN_HISTORY - ANALYSES_PER_TARGET) + many
        assertEquals("only the oldest of the address", listOf(1_001L), surplus(all))
    }

    @Test fun withEqualDates_theFirstToBeSavedGoes() {
        assertEquals(listOf(1L, 2L), surplus(history(ANALYSES_IN_HISTORY + 2).map { it.copy(date = 7) }))
    }

    @Test fun theNewOneStays_evenIfTheClockWentBack() {
        val old = history(ANALYSES_IN_HISTORY).map { it.copy(date = it.date + 1_000) }
        assertEquals(listOf(1L), surplus(old + analysis(9_999, date = 5)))
        val same = (1L..ANALYSES_PER_TARGET).map { analysis(it, "a.example", date = it + 1_000) }
        assertEquals(listOf(1L), surplus(same + analysis(9_999, "a.example", date = 5)))
    }

    @Test fun theLatestOfAFavoriteStays_andTheNextOldestGoes() {
        val all = history(ANALYSES_IN_HISTORY + 2)
        assertEquals(listOf(2L, 4L), surplus(all, all.last(), "site1.example", "site3.example", "never.analyzed"))
    }

    @Test fun whatAFavoriteIsComparedWith_staysWhileSomethingElseCanGo() {
        val favorite = (1L..3L).map { analysis(it, "a.example") }
        val all = favorite + history(ANALYSES_IN_HISTORY).drop(3)
        assertEquals(emptyList<Long>(), surplus(all, all.last(), "a.example"))
        val more = all + analysis(501) + analysis(502)
        assertEquals("1 is not compared any more", listOf(1L, 4L), surplus(more, more.last(), "a.example"))
    }

    @Test fun withFavoritesOnly_theirOldComparisonsGo_neverTheirLatest() {
        val targets = (1..ANALYSES_IN_HISTORY - 100).map { "site$it.example" }
        val before = targets.mapIndexed { i, target -> analysis(i + 1L, target) }
        val latest = targets.mapIndexed { i, target -> analysis(i + 1_001L, target) }
        assertEquals((1L..300L).toList(), surplus(before + latest, latest.last(), *targets.toTypedArray()))
        val tooMany = history(ANALYSES_IN_HISTORY + 10)
        assertEquals(emptyList<Long>(), surplus(tooMany, tooMany.last(), *tooMany.map { it.target }.toTypedArray()))
    }

    @Test fun manyAreDeletedInBatches() = runTest {
        val batches = mutableListOf<Int>()
        deleteInBatches((1L..900L).toList(), 400, allowed = { true }) { batches += it.size }
        assertEquals(listOf(400, 400, 100), batches)
    }

    @Test fun ifTheAccountChangesHalfway_nothingElseIsDeleted() = runTest {
        var signedIn = "A"
        val deleted = mutableListOf<Long>()
        deleteInBatches((1L..900L).toList(), 400, allowed = { signedIn == "A" }) {
            deleted += it
            signedIn = "B"
        }
        assertEquals((1L..400L).toList(), deleted)
    }
}
