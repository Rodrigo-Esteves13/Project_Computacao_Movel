package pt.ismai.farol.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** [emailConfirmed]: the user opened the link sent to [email], so the address is really theirs. */
data class AuthUser(val uid: String, val email: String?, val emailConfirmed: Boolean = true)

/** What the navigation gate needs to know about the account. */
sealed interface AuthSession {
    /** The first answer has not arrived yet. */
    data object Loading : AuthSession

    /** This build has no Firebase configuration: the app runs without accounts. */
    data object Unavailable : AuthSession

    data object SignedOut : AuthSession
    data class SignedIn(val user: AuthUser) : AuthSession
}

enum class AuthError {
    EMAIL_IN_USE,
    WEAK_PASSWORD,
    INVALID_CREDENTIALS,
    NO_INTERNET,
    REQUIRES_RECENT_LOGIN,
    /** The password typed to confirm a deletion is wrong. */
    WRONG_PASSWORD,
    /** The deletion stopped after erasing started: some data may be gone, some may remain. */
    DELETION_INCOMPLETE,
    TOO_MANY_REQUESTS,
    /** The server refuses the email address itself. */
    INVALID_EMAIL,
    USER_DISABLED,
    UNKNOWN,
}

/** A deletion of the account: still [running], or ended with [error]. */
data class DeletionState(val running: Boolean = false, val error: AuthError? = null)

/** Failure of an account operation; [error] is what the UI turns into a message. */
class AuthException(val error: AuthError, cause: Throwable? = null) : Exception(error.name, cause)

/** Contract between UI and the account provider. Implementation: data/auth. */
interface AuthRepository {
    val session: Flow<AuthSession>

    /** Failures arrive as [AuthException]. */
    suspend fun register(email: String, password: String): Result<Unit>
    suspend fun signIn(email: String, password: String): Result<Unit>
    fun signOut()

    /** Emails a link to choose a new password. Succeeds also when no account has that email. */
    suspend fun resetPassword(email: String): Result<Unit>

    /** Emails the signed-in user a link that proves the address is theirs. */
    suspend fun sendConfirmation(): Result<Unit> = Result.success(Unit)

    /** Asks again whether the email was confirmed, which happens in a browser; [session] then says so. */
    suspend fun refreshConfirmation() = Unit

    /** Deletes the account and everything stored under it, after [password] is confirmed again. */
    suspend fun deleteAccount(password: String): Result<Unit>

    /** Outlives the screen that asked for the deletion. */
    val deletionState: Flow<DeletionState> get() = emptyFlow()

    fun dismissDeletionError() = Unit
}

/** Local checks done before any request is made. */
object AuthValidator {
    const val MIN_PASSWORD_LENGTH = 6
    private val EMAIL = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""")

    fun isEmailValid(email: String): Boolean = EMAIL.matches(email.trim())

    fun isPasswordValid(password: String): Boolean = password.length >= MIN_PASSWORD_LENGTH
}
