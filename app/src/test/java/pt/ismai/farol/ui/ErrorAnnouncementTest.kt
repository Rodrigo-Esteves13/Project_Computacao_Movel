package pt.ismai.farol.ui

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

    @Test fun theResultError_isAnnounced() {
        compose.setContent { FarolTheme { ErrorContent(R.string.result_not_found, onRetry = {}) } }
        compose.onNodeWithText("Analysis not found.").assert(announced)
    }
}
