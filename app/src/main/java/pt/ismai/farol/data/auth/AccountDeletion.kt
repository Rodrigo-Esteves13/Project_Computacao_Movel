package pt.ismai.farol.data.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthException

private const val DELETION_TIMEOUT_MS = 30_000L
private const val ERASE_CAP_MS = 10 * 60_000L

/**
 * Erases the data and then the account. Nothing is erased unless the password is confirmed by
 * the server first, and every step has a time limit, so a lost connection ends in an error, not
 * an endless wait. The erasure also limits each page it deletes (see deleteInPages): its own limit
 * here is only a safety cap, so that a long history can be erased.
 *
 * A failure before erasing keeps its own error (wrong password, no internet). Once erasing has
 * started, any failure is DELETION_INCOMPLETE: part of the data may already be gone. The time
 * limit only stops the waiting: Firestore batches already sent stay queued and cannot be
 * cancelled, so they may still delete data later. The same goes for the last step: if the time
 * runs out while the account is being deleted, it may still be deleted after the error is shown.
 */
internal suspend fun eraseThenDelete(
    reauthenticate: suspend () -> Unit,
    erase: suspend () -> Unit,
    delete: suspend () -> Unit,
) {
    var erasing = false
    try {
        withTimeout(DELETION_TIMEOUT_MS) { reauthenticate() }
        erasing = true
        withTimeout(ERASE_CAP_MS) { erase() }
        withTimeout(DELETION_TIMEOUT_MS) { delete() }
    } catch (e: TimeoutCancellationException) {
        throw AuthException(if (erasing) AuthError.DELETION_INCOMPLETE else AuthError.NO_INTERNET, e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (erasing) throw AuthException(AuthError.DELETION_INCOMPLETE, e)
        throw e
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
