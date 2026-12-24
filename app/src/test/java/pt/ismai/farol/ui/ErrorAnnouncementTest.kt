package pt.ismai.farol.ui

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.ConnectionType
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.ui.screens.auth.AuthScreen
import pt.ismai.farol.ui.screens.auth.AuthViewModel
import pt.ismai.farol.ui.screens.network.NetworkContent
import pt.ismai.farol.ui.screens.network.NetworkUiState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.R
import pt.ismai.farol.ui.components.SearchField
import pt.ismai.farol.ui.screens.result.ErrorContent
import pt.ismai.farol.ui.theme.FarolTheme

/** TalkBack reads an error that appears on screen only if its node is a live region. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ErrorAnnouncementTest {
    @get:Rule val compose = createComposeRule()

    private val announced = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)

    @Test fun theFieldError_isAnnounced() {
        compose.setContent { FarolTheme { SearchField("x", onChange = {}, onSearch = {}, error = "Bad address") } }
        compose.onNodeWithText("Bad address", useUnmergedTree = true).assert(announced)
    }

    @Test fun theSignInFieldError_isAnnounced() {
        val viewModel = AuthViewModel(NoAuth, SavedStateHandle())
        viewModel.submit()
        compose.setContent { FarolTheme { AuthScreen(viewModel) } }
        compose.onNodeWithText("Enter a valid email address.", useUnmergedTree = true).assert(announced)
    }

    @Test fun theNetworkVerdict_isAnnounced() {
        val exposure = Check("exposure", "Port exposure", CheckState.WARNING, "summary", "detail", 12, 15)
        val result = NetworkResult("8.8.8.8", ConnectionType.WIFI, listOf(22), emptyList(), exposure)
        compose.setContent {
            FarolTheme { NetworkContent(NetworkUiState.Success(result), onCheck = {}, onBack = {}) }
        }
        compose.onNodeWithText("Needs attention", substring = true).assert(announced)
    }

    private object NoAuth : AuthRepository {
        override val session: Flow<AuthSession> = flowOf(AuthSession.SignedOut)
        override suspend fun register(email: String, password: String): Result<Unit> = Result.success(Unit)
        override suspend fun signIn(email: String, password: String): Result<Unit> = Result.success(Unit)
        override suspend fun resetPassword(email: String): Result<Unit> = Result.success(Unit)
        override fun signOut() = Unit
        override suspend fun deleteAccount(password: String): Result<Unit> = Result.success(Unit)
    }

    @Test fun theResultError_isAnnounced() {
        compose.setContent { FarolTheme { ErrorContent(R.string.result_not_found, onRetry = {}) } }
        compose.onNodeWithText("Analysis not found.").assert(announced)
    }
}
