package pt.ismai.farol.data.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthException

private const val DELETION_TIMEOUT_MS = 30_000L

/**
 * Erases the data and then the account. Nothing is erased unless the server answers first, and
 * the whole sequence has a time limit, so a lost connection ends in an error, not an endless wait.
 */
internal suspend fun eraseThenDelete(
    confirmServer: suspend () -> Unit,
    erase: suspend () -> Unit,
    delete: suspend () -> Unit,
) {
    try {
        withTimeout(DELETION_TIMEOUT_MS) {
            confirmServer()
            erase()
            delete()
        }
    } catch (e: TimeoutCancellationException) {
        throw AuthException(AuthError.NO_INTERNET, e)
    }
}

/**
 * Runs work in [scope], so it goes on when the caller is cancelled (the user leaves the screen).
 * While it runs, another call waits for the same work and does not start a second one.
 */
internal class SingleRun<T>(private val scope: CoroutineScope) {
    private var running: Deferred<T>? = null

    suspend fun run(block: suspend () -> T): T {
        val work = synchronized(this) {
            running?.takeIf { it.isActive } ?: scope.async { block() }.also { running = it }
        }
        return work.await()
    }
}
