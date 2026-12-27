package pt.ismai.farol.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.ui.screens.history.HistoryBody
import pt.ismai.farol.ui.screens.history.HistoryUiState
import pt.ismai.farol.ui.theme.FarolTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryArchiveTest {
    @get:Rule val compose = createComposeRule()

    private fun ready(count: Int) = HistoryUiState.Ready(
        (1..count).map { AnalysisSummary(it.toLong(), "site$it.com", TargetType.DOMAIN, 80, 1_000_000L - it) },
    )

    @Test fun theFifteenNewestAreRecent_theRestArchived() {
        val state = ready(17)
        assertEquals((1L..15L).toList(), state.recent.map { it.id })
        assertEquals(listOf(16L, 17L), state.archived.map { it.id })
        assertEquals(emptyList<AnalysisSummary>(), ready(15).archived)
    }

    @Test fun archivedAnalysesAppearOnlyAfterOpeningTheArchive() {
        compose.setContent { FarolTheme { HistoryBody(ready(17), Modifier, { _, _ -> }, {}) } }
        val list = compose.onNode(hasScrollAction())

        list.performScrollToNode(hasText("Show archived (2)"))
        compose.onNodeWithText("site16.com").assertDoesNotExist()
        compose.onNodeWithText("Show archived (2)").performClick()
        list.performScrollToNode(hasText("site17.com"))
        compose.onNodeWithText("site17.com").assertExists()
    }

    @Test fun theLimitsAreExplained_evenWithNothingArchived() {
        compose.setContent { FarolTheme { HistoryBody(ready(1), Modifier, { _, _ -> }, {}) } }
        compose.onNodeWithText("up to 500, and for each address up to 20", substring = true).assertExists()
        compose.onNodeWithText("archived", substring = true).assertDoesNotExist()
    }
}
