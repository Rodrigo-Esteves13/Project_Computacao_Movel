package pt.ismai.farol.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.data.auth.authErrorFor
import pt.ismai.farol.data.auth.reauthErrorFor
import pt.ismai.farol.domain.AuthError

class AuthErrorsTest {
    @Test fun collision_isEmailInUse() {
        assertEquals(AuthError.EMAIL_IN_USE, authErrorFor(FirebaseAuthUserCollisionException("c", "m")))
    }

    @Test fun weakPassword_isNotConfusedWithInvalidCredentials() {
        assertEquals(AuthError.WEAK_PASSWORD, authErrorFor(FirebaseAuthWeakPasswordException("c", "m", "short")))
    }

    @Test fun wrongEmailOrPassword_giveTheSameAnswer() {
        val badPassword = authErrorFor(FirebaseAuthInvalidCredentialsException("c", "m"))
        val unknownUser = authErrorFor(FirebaseAuthInvalidUserException("c", "m"))
        assertEquals(AuthError.INVALID_CREDENTIALS, badPassword)
        assertEquals(badPassword, unknownUser)
    }

    @Test fun aWrongPasswordWhenDeleting_isWrongPassword_andOtherErrorsKeepTheirMeaning() {
        assertEquals(AuthError.WRONG_PASSWORD, reauthErrorFor(FirebaseAuthInvalidCredentialsException("c", "m")))
        assertEquals(AuthError.NO_INTERNET, reauthErrorFor(FirebaseNetworkException("offline")))
    }

    @Test fun tooManyAttempts_aBadEmail_andADisabledAccount_haveTheirOwnAnswers() {
        assertEquals(AuthError.TOO_MANY_REQUESTS, authErrorFor(FirebaseTooManyRequestsException("m")))
        assertEquals(
            AuthError.INVALID_EMAIL,
            authErrorFor(FirebaseAuthInvalidCredentialsException("ERROR_INVALID_EMAIL", "m")),
        )
        val disabled = FirebaseAuthInvalidUserException("ERROR_USER_DISABLED", "m")
        assertEquals(AuthError.USER_DISABLED, authErrorFor(disabled))
        assertEquals("not a wrong password", AuthError.USER_DISABLED, reauthErrorFor(disabled))
    }

    @Test fun recentLogin_network_andFallback() {
        assertEquals(AuthError.REQUIRES_RECENT_LOGIN, authErrorFor(FirebaseAuthRecentLoginRequiredException("c", "m")))
        assertEquals(AuthError.NO_INTERNET, authErrorFor(FirebaseNetworkException("offline")))
        assertEquals(AuthError.UNKNOWN, authErrorFor(IllegalStateException()))
    }
}
