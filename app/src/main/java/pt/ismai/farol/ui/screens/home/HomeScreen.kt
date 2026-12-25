package pt.ismai.farol.ui.screens.home

import androidx.compose.material3.TextButton
import pt.ismai.farol.ui.components.rememberFeedback
import pt.ismai.farol.ui.components.Cue
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.ui.components.SearchField
import pt.ismai.farol.ui.components.EmptyState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.components.stateForScore
import pt.ismai.farol.ui.screens.common.ErrorWithRetry
import pt.ismai.farol.ui.screens.common.formatDate
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.screens.common.readableWidth

private val SPACING = 16.dp
private val EMPTY_HEIGHT = 220.dp
private const val EXAMPLE = "example.com"

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onAnalyze: (String) -> Unit,
    onOpenAnalysis: (analysisId: Long, target: String) -> Unit,
    onNetwork: () -> Unit,
    onCheckCopied: () -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val latest by viewModel.latest.collectAsStateWithLifecycle()
    val latestError by viewModel.latestError.collectAsStateWithLifecycle()
    val latestLoaded by viewModel.latestLoaded.collectAsStateWithLifecycle()
    Scaffold { padding ->
        HomeContent(
            ui = ui,
            latest = latest,
            latestError = latestError,
            latestLoaded = latestLoaded,
            onRetryLatest = viewModel::retryLatest,
            onNetwork = onNetwork,
            onCheckCopied = onCheckCopied,
            onTextChange = viewModel::changeText,
            onAnalyze = { viewModel.validate()?.let(onAnalyze) },
            onOpenAnalysis = onOpenAnalysis,
            modifier = Modifier.padding(padding).readableWidth(),
        )
    }
}

@Composable
private fun HomeContent(
    ui: HomeUi,
    latest: List<AnalysisSummary>,
    @StringRes latestError: Int?,
    latestLoaded: Boolean,
    onRetryLatest: () -> Unit,
    onNetwork: () -> Unit,
    onCheckCopied: () -> Unit,
    onTextChange: (String) -> Unit,
    onAnalyze: () -> Unit,
    onOpenAnalysis: (Long, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(SPACING),
        verticalArrangement = Arrangement.spacedBy(SPACING),
    ) {
        item { Header() }
        item {
            SearchField(ui.text, onTextChange, onAnalyze, Modifier.fillMaxWidth(), ui.error?.let { stringResource(it) })
        }
        item {
            val feedback = rememberFeedback()
            Button(
                onClick = { feedback.play(Cue.TAP); onAnalyze() },
                enabled = ui.text.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.home_analyze))
            }
        }
        item {
            val feedback = rememberFeedback()
            ShortcutCard(Icons.Filled.ContentPaste, R.string.home_shortcut_copied, R.string.home_shortcut_copied_how) {
                feedback.play(Cue.TAP)
                onCheckCopied()
            }
        }
        item { ShortcutCard(Icons.Filled.Wifi, R.string.home_shortcut_network, onClick = onNetwork) }
        item { Text(stringResource(R.string.home_latest), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
        if (latestError != null) {
            item { ErrorWithRetry(latestError, onRetryLatest) }
        } else if (!latestLoaded) {
            item { Box(Modifier.fillMaxWidth(), Alignment.Center) { CircularProgressIndicator() } }
        } else if (latest.isEmpty()) {
            item {
                // A minimum: with large text the sentence needs more than the usual height.
                EmptyState(Icons.Filled.History, stringResource(R.string.home_no_analyses), Modifier.heightIn(min = EMPTY_HEIGHT))
            }
            item {
                TextButton(onClick = { onTextChange(EXAMPLE); onAnalyze() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.home_try_example, EXAMPLE))
                }
            }
        } else {
            items(latest, key = { it.id }) { AnalysisListItem(it) { onOpenAnalysis(it.id, it.target) } }
        }
    }
}

@Composable
private fun Header() {
    Column {
        Text(stringResource(R.string.app_name), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.home_subtitle), style = MaterialTheme.typography.bodyLarge)
    }
}

/** For what is not in the bottom bar. [how] explains it when the name is not enough. */
@Composable
private fun ShortcutCard(icon: ImageVector, @StringRes name: Int, @StringRes how: Int? = null, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(SPACING), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 12.dp), Arrangement.spacedBy(4.dp)) {
                Text(stringResource(name), style = MaterialTheme.typography.titleSmall)
                how?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun AnalysisListItem(analysis: AnalysisSummary, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { StateIcon(analysis.score?.let { stateForScore(it) } ?: CheckState.UNAVAILABLE) },
        headlineContent = { Text(analysis.target) },
        supportingContent = { Text(formatDate(analysis.date)) },
        trailingContent = {
            analysis.score?.let { Text(stringResource(R.string.home_score_value, it)) }
        },
    )
}

