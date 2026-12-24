package pt.ismai.farol.data

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.data.auth.SingleRun
import pt.ismai.farol.data.auth.eraseThenDelete
import pt.ismai.farol.data.firestore.deleteInPages
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthException

@OptIn(ExperimentalCoroutinesApi::class)
class AccountDeletionRunTest {
    private val steps = mutableListOf<String>()

    private suspend fun errorOf(block: suspend () -> Unit): AuthError =
        (runCatching { block() }.exceptionOrNull() as AuthException).error

    @Test fun dataIsErasedBeforeTheAccount() = runTest {
        eraseThenDelete({ steps += "password" }, { steps += "erase" }, { steps += "delete" })
        assertEquals(listOf("password", "erase", "delete"), steps)
    }

    @Test fun aWrongPasswordErasesNothingAndKeepsItsOwnError() = runTest {
        val error = errorOf {
            eraseThenDelete(
                { throw AuthException(AuthError.WRONG_PASSWORD) }, { steps += "erase" }, { steps += "delete" },
            )
        }
        assertEquals(AuthError.WRONG_PASSWORD, error)
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun nothingIsErasedWhenTheServerDoesNotAnswer() = runTest {
        val error = errorOf { eraseThenDelete({ awaitCancellation() }, { steps += "erase" }, { steps += "delete" }) }
        assertEquals(AuthError.NO_INTERNET, error)
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun anErasureThatHangs_saysTheDeletionDidNotFinish_andKeepsTheAccount() = runTest {
        val error = errorOf { eraseThenDelete({}, { awaitCancellation() }, { steps += "delete" }) }
        assertEquals(AuthError.DELETION_INCOMPLETE, error)
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun aLongErasureMadeOfQuickPagesIsNotCutShort() = runTest {
        var left = 1_100
        eraseThenDelete(
            {},
            { deleteInPages(400) { delay(20_000); minOf(left, 400).also { left -= it } } },
            { steps += "delete" },
        )
        assertEquals(0, left)
        assertEquals(listOf("delete"), steps)
    }

    @Test fun aPageThatHangs_saysTheDeletionDidNotFinish() = runTest {
        val error = errorOf { eraseThenDelete({}, { deleteInPages(400) { awaitCancellation() } }, { steps += "delete" }) }
        assertEquals(AuthError.DELETION_INCOMPLETE, error)
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun aFailureAfterErasingStarted_saysTheDeletionDidNotFinish() = runTest {
        assertEquals(
            AuthError.DELETION_INCOMPLETE,
            errorOf { eraseThenDelete({}, { throw IOException("offline") }, {}) },
        )
        assertEquals(
            AuthError.DELETION_INCOMPLETE,
            errorOf { eraseThenDelete({}, {}, { throw IllegalStateException("rejected") }) },
        )
    }

    @Test fun theWorkGoesOnWhenTheCallerLeaves_andIsNotStartedTwice() = runTest {
        val runner = SingleRun<Unit>(backgroundScope)
        val gate = CompletableDeferred<Unit>()
        val work: suspend () -> Unit = { steps += "start"; gate.await(); steps += "end" }

        val first = launch { runner.run(work) }
        runCurrent()
        first.cancelAndJoin() // the screen closes
        val second = launch { runner.run(work) }
        runCurrent()
        gate.complete(Unit)
        second.join()

        assertEquals(listOf("start", "end"), steps)
    }
}
