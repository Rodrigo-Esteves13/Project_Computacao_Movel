package pt.ismai.farol.ui.screens.result

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.ismai.farol.MainActivity
import pt.ismai.farol.R
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.Lookalike
import pt.ismai.farol.domain.LookalikeKind
import pt.ismai.farol.domain.LookalikeWarning
import pt.ismai.farol.domain.ScoreCalculator
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.ui.components.LoadingCard
import pt.ismai.farol.ui.components.CheckCard
import pt.ismai.farol.ui.components.ScoreGauge
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.formatDate
import pt.ismai.farol.util.AndroidTexts

private val SPACING = 16.dp

/** Errors that trying again cannot change. */
private val FINAL_ERRORS = setOf(
    R.string.error_domain, R.string.error_invalid, R.string.error_private_address,
    R.string.result_not_found, R.string.detail_not_found,
)

@Composable
fun ResultScreen(
    viewModel: ResultViewModel,
    target: String,
    onBack: () -> Unit,
    onDetail: (analysisId: Long, check: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val title = stringResource(R.string.result_share)
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            BackTopBar(target, onBack) {
                // Only a finished result can be kept or shared: not an error, not half an analysis.
                if ((state as? ResultUiState.Success)?.progress?.finished == true) {
                    ResultActions(
                        favorite = favorite,
                        onToggle = viewModel::toggleFavorite,
                        onShare = { viewModel.report(AndroidTexts(context))?.let { share(context, it, title) } },
                    )
                }
            }
        },
    ) { padding ->
        ResultContent(state, offline, viewModel::reanalyze, viewModel::retry, onDetail, Modifier.padding(padding))
    }
}

@Composable
private fun RowScope.ResultActions(favorite: Boolean, onToggle: () -> Unit, onShare: () -> Unit) {
    IconButton(onClick = onToggle) {
        val label = if (favorite) R.string.result_favorite_remove else R.string.result_favorite_add
        Icon(
            if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
            contentDescription = stringResource(label),
            tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
    IconButton(onClick = onShare) {
        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.result_share))
    }
}

@Composable
private fun ResultContent(
    state: ResultUiState,
    offline: Boolean,
    onReanalyze: () -> Unit,
    onRetry: () -> Unit,
    onDetail: (Long, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        ResultUiState.Loading -> Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        is ResultUiState.Error -> ErrorContent(state.message, onRetry, modifier)
        is ResultUiState.Success -> ResultList(state.progress, offline, onReanalyze, onDetail, modifier)
    }
}

@Composable
private fun ResultList(
    progress: AnalysisProgress,
    offline: Boolean,
    onReanalyze: () -> Unit,
    onDetail: (Long, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lookalike = remember(progress.target, progress.type) {
        if (progress.type == TargetType.DOMAIN) Lookalike.detect(progress.target) else null
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(SPACING),
        verticalArrangement = Arrangement.spacedBy(SPACING),
    ) {
        item { ScoreGauge(progress.score, Modifier.fillMaxWidth(), analyzing = !progress.finished) }
        lookalike?.let { warning -> item { LookalikeCard(warning) } }
        if (progress.finished) item { ScoreBasis(progress.completed, progress.score, progress.scoreSettings) }
        progress.date?.let { date -> item { SavedDataNote(date, offline) } }
        items(progress.completed, key = { it.id }) { v ->
            CheckCard(v, onClick = progress.analysisId?.let { id -> { onDetail(id, v.id) } })
        }
        items(progress.pending, key = { it }) { id ->
            LoadingCard(Checks.titleRes(id)?.let { stringResource(it) } ?: id)
        }
        item { Text(stringResource(R.string.result_notice), style = MaterialTheme.typography.bodySmall) }
        item {
            OutlinedButton(onClick = onReanalyze, enabled = progress.finished && !offline, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.result_reanalyze))
            }
        }
    }
}

/** Saved or cached data: says when it was collected, and that it cannot be refreshed while offline. */
@Composable
private fun SavedDataNote(date: Long, offline: Boolean) {
    val text = if (offline) R.string.result_saved_offline else R.string.result_saved
    Text(stringResource(text, formatDate(date)), style = MaterialTheme.typography.bodyMedium)
}

/** A hint, not a verdict: the name may be imitating a known one. It does not change the score. */
@Composable
private fun LookalikeCard(warning: LookalikeWarning) {
    val reason = when (warning.kind) {
        LookalikeKind.MIXED_ALPHABETS -> stringResource(R.string.lookalike_mixed, warning.shown)
        LookalikeKind.OTHER_ALPHABET -> stringResource(R.string.lookalike_other, warning.shown)
        LookalikeKind.SIMILAR_TO_BRAND -> stringResource(R.string.lookalike_brand, warning.brand.orEmpty())
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(SPACING), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.lookalike_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

/** Says how many checks the score rests on and why it was held down, or why there is no score. */
@Composable
private fun ScoreBasis(checks: List<Check>, score: Int?, parameters: String?) {
    if (score == null) {
        Text(
            if (parameters == null) {
                stringResource(R.string.result_no_score, ScoreWeights.MIN_ANSWERED_CHECKS)
            } else {
                stringResource(R.string.result_no_score_custom, ScoreWeights.MIN_ANSWERED_CHECKS)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    val coverage = ScoreCalculator.coverage(checks, ScoreSettings.decode(parameters))
    val cap = ScoreCalculator.cap(checks, ScoreSettings.decode(parameters))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.result_basis, coverage.available, coverage.total),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (parameters != null) {
            Text(stringResource(R.string.result_custom_weights), style = MaterialTheme.typography.bodyMedium)
        }
        if (cap != null) {
            val reason = when (cap.checkId) {
                CheckId.CERTIFICATE -> R.string.result_cap_certificate
                CheckId.REPUTATION -> R.string.result_cap_reputation
                CheckId.REDIRECT -> R.string.result_cap_redirect
                else -> R.string.result_cap_exposure
            }
            Text(stringResource(reason, cap.limit), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun ErrorContent(message: Int, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(SPACING),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(message),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        if (message !in FINAL_ERRORS) {
            Button(onClick = onRetry, modifier = Modifier.padding(top = SPACING)) {
                Text(stringResource(R.string.result_try_again))
            }
        }
    }
}

private fun share(context: Context, text: String, title: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    // Farol also receives shared text: without this it would offer to analyze its own report.
    val chooser = Intent.createChooser(sendIntent, title)
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java)))
    context.startActivity(chooser)
}
