package pt.ismai.farol.data.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthException
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.AuthUser
import pt.ismai.farol.domain.DeletionState

/**
 * Maps a Firebase failure to what the UI shows. Wrong email and wrong password give the same
 * answer on purpose, so the app never reveals which accounts exist.
 */
fun authErrorFor(error: Throwable): AuthError = when (error) {
    // The weak-password exception is a subtype of the invalid-credentials one: keep it first.
    is FirebaseAuthWeakPasswordException -> AuthError.WEAK_PASSWORD
    is FirebaseAuthUserCollisionException -> AuthError.EMAIL_IN_USE
    is FirebaseAuthInvalidCredentialsException ->
        if (error.errorCode == "ERROR_INVALID_EMAIL") AuthError.INVALID_EMAIL else AuthError.INVALID_CREDENTIALS
    is FirebaseAuthInvalidUserException ->
        if (error.errorCode == "ERROR_USER_DISABLED") AuthError.USER_DISABLED else AuthError.INVALID_CREDENTIALS
    is FirebaseTooManyRequestsException -> AuthError.TOO_MANY_REQUESTS
    is FirebaseAuthRecentLoginRequiredException -> AuthError.REQUIRES_RECENT_LOGIN
    is FirebaseNetworkException -> AuthError.NO_INTERNET
    else -> AuthError.UNKNOWN
}

/** When confirming the password before a deletion the email is known, so the answer can be precise. */
internal fun reauthErrorFor(error: Throwable): AuthError = when (val mapped = authErrorFor(error)) {
    AuthError.INVALID_CREDENTIALS -> AuthError.WRONG_PASSWORD
    else -> mapped
}

/**
 * [eraseUserData] removes what is stored under an account; it runs before the account itself is
 * deleted, because after that the security rules no longer let anyone reach the data.
 */
internal class FirebaseAuthRepository(
    private val auth: FirebaseAuth,
    private val eraseUserData: suspend (uid: String) -> Unit,
    /** Called when a deletion ends, well or not. */
    private val erasureEnded: () -> Unit,
    /** Lives as long as the app: a deletion must not stop halfway because a screen closed. */
    scope: CoroutineScope,
) : AuthRepository {

    private val deletion = SingleRun<Result<Unit>>(scope)

    override val deletionState = MutableStateFlow(DeletionState())

    override fun dismissDeletionError() {
        if (!deletionState.value.running) deletionState.value = DeletionState()
    }

    override val session: Flow<AuthSession> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebase ->
            val user = firebase.currentUser
            trySend(
                if (user == null) AuthSession.SignedOut else AuthSession.SignedIn(AuthUser(user.uid, user.email)),
            )
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    override suspend fun register(email: String, password: String): Result<Unit> = call {
        dismissDeletionError()
        auth.createUserWithEmailAndPassword(email.trim(), password).await()
    }

    override suspend fun signIn(email: String, password: String): Result<Unit> = call {
        dismissDeletionError()
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    override fun signOut() {
        dismissDeletionError()
        auth.signOut()
    }

    override suspend fun resetPassword(email: String): Result<Unit> = call {
        try {
            auth.sendPasswordResetEmail(email.trim()).await()
        } catch (e: FirebaseAuthInvalidUserException) {
            // No such account: answer as if the email was sent, so accounts are not revealed.
        }
    }

    override suspend fun deleteAccount(password: String): Result<Unit> = deletion.run {
        deletionState.value = DeletionState(running = true)
        val result = call {
            val user = auth.currentUser ?: return@call
            val email = user.email ?: throw AuthException(AuthError.UNKNOWN)
            if (password.isEmpty()) throw AuthException(AuthError.WRONG_PASSWORD)
            try {
                eraseThenDelete(
                    // Firebase only deletes an account after a recent sign-in: confirming the password
                    // counts as one. Done before erasing, so a wrong password never loses any data.
                    reauthenticate = {
                        try {
                            user.reauthenticate(EmailAuthProvider.getCredential(email, password)).await()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            throw AuthException(reauthErrorFor(e), e)
                        }
                    },
                    erase = { eraseUserData(user.uid) },
                    delete = { user.delete().await() },
                )
            } finally {
                erasureEnded()
            }
        }
        val error = result.exceptionOrNull()?.let { (it as? AuthException)?.error ?: AuthError.UNKNOWN }
        deletionState.value = DeletionState(error = error)
        result
    }

    /** Like runCatching, but cancellation is not a failure and errors are already mapped. */
    private suspend fun call(block: suspend () -> Unit): Result<Unit> = try {
        block()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e as? AuthException ?: AuthException(authErrorFor(e), e))
    }
}

/** Used when the build has no Firebase configuration: nobody can sign in, and nobody has to. */
internal class UnavailableAuthRepository : AuthRepository {
    override val session: Flow<AuthSession> = kotlinx.coroutines.flow.flowOf(AuthSession.Unavailable)

    override suspend fun register(email: String, password: String): Result<Unit> = unavailable()
    override suspend fun signIn(email: String, password: String): Result<Unit> = unavailable()
    override fun signOut() = Unit
    override suspend fun resetPassword(email: String): Result<Unit> = unavailable()
    override suspend fun deleteAccount(password: String): Result<Unit> = unavailable()

    private fun unavailable(): Result<Unit> = Result.failure(AuthException(AuthError.UNKNOWN))
}
