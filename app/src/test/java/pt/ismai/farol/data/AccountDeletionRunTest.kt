package pt.ismai.farol.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.data.auth.SingleRun
import pt.ismai.farol.data.auth.eraseThenDelete
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthException

@OptIn(ExperimentalCoroutinesApi::class)
class AccountDeletionRunTest {
    private val steps = mutableListOf<String>()

    @Test fun dataIsErasedBeforeTheAccount() = runTest {
        eraseThenDelete({ steps += "server" }, { steps += "erase" }, { steps += "delete" })
        assertEquals(listOf("server", "erase", "delete"), steps)
    }

    @Test fun nothingIsErasedWhenTheServerDoesNotAnswer() = runTest {
        val error = runCatching {
            eraseThenDelete({ awaitCancellation() }, { steps += "erase" }, { steps += "delete" })
        }.exceptionOrNull()
        assertEquals(AuthError.NO_INTERNET, (error as AuthException).error)
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun anErasureThatHangsEndsInAnErrorAndKeepsTheAccount() = runTest {
        val error = runCatching {
            eraseThenDelete({}, { awaitCancellation() }, { steps += "delete" })
        }.exceptionOrNull()
        assertEquals(AuthError.NO_INTERNET, (error as AuthException).error)
        assertEquals(emptyList<String>(), steps)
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
