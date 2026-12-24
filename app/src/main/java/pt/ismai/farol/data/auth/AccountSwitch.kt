package pt.ismai.farol.data.auth

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import pt.ismai.farol.domain.AuthSession

/**
 * The signed-in uid (or null), given out only after [clean] has removed what the previous account
 * left on the device. It covers every way a session ends: the button, a deletion, Firebase signing
 * out by itself, even while the app was closed, thanks to the saved last uid. Nothing is touched
 * while the session is still loading.
 */
internal fun Flow<AuthSession>.uidsAfterCleanup(
    lastUid: suspend () -> String?,
    clean: suspend () -> Unit,
    remember: suspend (String?) -> Unit,
    /** Somebody signs in after the app was used without an account: what the guest left goes too. */
    arrive: suspend () -> Unit = {},
): Flow<String?> = filter { it !is AuthSession.Loading }
    .map { (it as? AuthSession.SignedIn)?.user?.uid }
    .distinctUntilChanged()
    .onEach { uid ->
        try {
            val last = lastUid()
            if (last != null && last != uid) clean()
            if (last == null && uid != null) arrive()
            remember(uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The saved uid stays, so the next start tries again.
            Log.w("Farol", "Could not clean up after the previous account", e)
        }
    }
