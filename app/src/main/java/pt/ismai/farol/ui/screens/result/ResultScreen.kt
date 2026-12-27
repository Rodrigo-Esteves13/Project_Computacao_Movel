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
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.ismai.farol.MainActivity
import pt.ismai.farol.R
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.Lookalike
import pt.ismai.farol.ui.screens.common.lookalikeReason
import pt.ismai.farol.domain.LookalikeWarning
import pt.ismai.farol.domain.ScoreCalculator
import pt.ismai.farol.domain.ScoreCapText
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.TrustedSitesRepository
import androidx.compose.ui.graphics.Color
import pt.ismai.farol.domain.ReferenceText
import pt.ismai.farol.ui.components.LocalVerdictLevels
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.components.CheckCard
import pt.ismai.farol.ui.components.LoadingCard
import pt.ismai.farol.ui.components.ReanalyzeButton
import pt.ismai.farol.ui.components.ScoreGauge
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.ConfirmDialog
import pt.ismai.farol.ui.screens.common.formatDate
import pt.ismai.farol.ui.screens.common.readableWidth
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.ui.screens.trust.TrustCard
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
    /** The link the user came from, or null if the address was typed. */
    link: String? = null,
    /** Back to the app the link was in. */
    onLeave: () -> Unit = {},
    /** Set when nobody is signed in: favorites need an account. */
    onSignIn: (() -> Unit)? = null,
    /** Leads to where the user can add their own VirusTotal key; null if this build cannot keep one. */
    onAddKey: (() -> Unit)? = null,
    /** Where the user can add the site to the ones that open without a question. */
    trusted: TrustedSitesRepository? = null,
) {
    val hasKey by viewModel.hasVirusTotalKey.collectAsStateWithLifecycle()
    var askingToSignIn by rememberSaveable { mutableStateOf(false) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val title = stringResource(R.string.result_share)
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val levels = LocalVerdictLevels.current
    Scaffold(
        topBar = {
            BackTopBar(target, onBack, TextOverflow.StartEllipsis) {
                // Only a finished result can be kept or shared: not an error, not half an analysis.
                if ((state as? ResultUiState.Success)?.progress?.finished == true) {
                    ResultActions(
                        favorite = favorite,
                        onToggle = { if (onSignIn != null) askingToSignIn = true else viewModel.toggleFavorite() },
                        onShare = { viewModel.report(AndroidTexts(context), levels)?.let { share(context, it, title) } },
                    )
                }
            }
        },
    ) { padding ->
        ResultContent(
            state, offline, viewModel::reanalyze, viewModel::retry, onDetail,
            Modifier.padding(padding).readableWidth(),
            addKey = onAddKey?.let { { AddKeyNote(hasKey, it) } },
            next = link?.let { { score, imitation, reference -> LinkCard(it, score, imitation, reference, onLeave) } },
            trusted = trusted,
        )
    }
    if (askingToSignIn && onSignIn != null) {
        ConfirmDialog(
            title = R.string.favorites_account_title,
            target = stringResource(R.string.favorites_account_text),
            onConfirm = {
                askingToSignIn = false
                onSignIn()
            },
            onCancel = { askingToSignIn = false },
            confirmLabel = R.string.account_sign_in,
        )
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
    /** Shown where a missing VirusTotal answer is explained. */
    addKey: (@Composable () -> Unit)? = null,
    /** What to do next, under the conclusion of a finished analysis. */
    next: (@Composable (score: Int?, imitation: Boolean, reference: Int?) -> Unit)? = null,
    trusted: TrustedSitesRepository? = null,
) {
    when (state) {
        ResultUiState.Loading -> Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        is ResultUiState.Error -> ErrorContent(state.message, onRetry, modifier)
        is ResultUiState.Success -> ResultList(state.progress, offline, onReanalyze, onDetail, modifier, addKey, next, trusted)
    }
}

@Composable
private fun ResultList(
    progress: AnalysisProgress,
    offline: Boolean,
    onReanalyze: () -> Unit,
    onDetail: (Long, String) -> Unit,
    modifier: Modifier = Modifier,
    addKey: (@Composable () -> Unit)? = null,
    next: (@Composable (score: Int?, imitation: Boolean, reference: Int?) -> Unit)? = null,
    trusted: TrustedSitesRepository? = null,
) {
    var technicalOpen by rememberSaveable { mutableStateOf(false) }
    val lookalike = remember(progress.target, progress.type) {
        if (progress.type == TargetType.DOMAIN) Lookalike.detect(progress.target) else null
    }
    val settings = remember(progress.scoreSettings) { ScoreSettings.decode(progress.scoreSettings) }
    val reference = remember(progress) {
        if (progress.finished) ScoreCalculator.reference(progress.completed, settings, lookalike != null) else null
    }
    val (technical, essential) = progress.completed.partition { isTechnical(it, progress.type) }
    val (technicalPending, essentialPending) = progress.pending.partition { isTechnical(it, progress.type) }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(SPACING),
        verticalArrangement = Arrangement.spacedBy(SPACING),
    ) {
        item {
            ScoreGauge(progress.score, Modifier.fillMaxWidth(), analyzing = !progress.finished) {
                if (progress.finished) Conclusion(progress.score, lookalike != null, settings, reference, progress.completed)
            }
        }
        lookalike?.let { warning -> item { LookalikeCard(warning) } }
        if (progress.finished) {
            next?.let { item { it(progress.score, lookalike != null, reference) } }
            item {
                ScoreBasis(progress.completed, progress.score, progress.scoreSettings, imitation = lookalike != null, addKey)
            }
            if (trusted != null && progress.type == TargetType.DOMAIN) {
                item { TrustCard(trusted, progress.target, progress.score, lookalike != null, reference) }
            }
        }
        progress.date?.let { date -> item { SavedDataNote(date, offline) } }
        checks(essential, essentialPending, progress.analysisId, onDetail)
        if (technical.isNotEmpty() || technicalPending.isNotEmpty()) {
            item(key = "technical") { TechnicalHeader(technical, technicalOpen) { technicalOpen = it } }
            if (technicalOpen) checks(technical, technicalPending, progress.analysisId, onDetail)
        }
        item {
            ReanalyzeButton(analyzing = !progress.finished, offline = offline, onClick = onReanalyze)
        }
    }
}

private fun LazyListScope.checks(
    completed: List<Check>,
    pending: List<String>,
    analysisId: Long?,
    onDetail: (Long, String) -> Unit,
) {
    items(completed, key = { it.id }) { v ->
        CheckCard(v, onClick = analysisId?.let { id -> { onDetail(id, v.id) } })
    }
    items(pending, key = { it }) { id ->
        LoadingCard(Checks.titleRes(id)?.let { stringResource(it) } ?: id)
    }
}

/** What the number means for someone about to open the address, and its limit. */
@Composable
private fun Conclusion(score: Int?, imitation: Boolean, settings: ScoreSettings?, reference: Int?, checks: List<Check>) {
    // Next to the number, because it changes what the number means.
    if (score != null && settings != null) {
        val own = stringResource(R.string.result_custom_weights)
        Text(
            if (reference == null) own else own + " " + stringResource(ReferenceText.of(settings, checks), reference),
            modifier = Modifier.padding(top = 8.dp),
            textAlign = TextAlign.Center,
            color = if (reference != null && reference < score) MaterialTheme.colorScheme.error else Color.Unspecified,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Text(
        stringResource(LocalVerdictLevels.current.text(score, imitation, reference)),
        modifier = Modifier.padding(top = 12.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
    )
    // Next to a critical result, a note about high scores only confuses.
    if (score != null && !LocalVerdictLevels.current.needsConfirmation(score, reference)) {
        Text(
            stringResource(R.string.result_notice),
            modifier = Modifier.padding(top = 4.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Saved or cached data: says when it was collected, and that it cannot be refreshed while offline. */
@Composable
private fun SavedDataNote(date: Long, offline: Boolean) {
    val text = if (offline) R.string.result_saved_offline else R.string.result_saved
    Text(stringResource(text, formatDate(date)), style = MaterialTheme.typography.bodyMedium)
}

/** A hint, not a verdict: the name may be imitating a known one. The score is then never "Good". */
@Composable
private fun LookalikeCard(warning: LookalikeWarning) {
    val reason = lookalikeReason(warning)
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

/** The reputation is the only check against lists of known threats, and it needs the user's own key. */
@Composable
private fun AddKeyNote(hasKey: Boolean, onAddKey: () -> Unit) {
    var asked by rememberSaveable { mutableStateOf(false) }
    if (!hasKey) {
        OutlinedButton(onClick = { asked = true; onAddKey() }) { Text(stringResource(R.string.result_add_key)) }
    } else if (asked) {
        Text(stringResource(R.string.result_key_added), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Says what was not checked, how many checks the score rests on and why it was held down. */
@Composable
private fun ScoreBasis(
    checks: List<Check>,
    score: Int?,
    parameters: String?,
    imitation: Boolean,
    addKey: (@Composable () -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Without a key (or an answer) a clean result must not read as "not on any threat list".
        if (checks.any { it.id == CheckId.REPUTATION && it.state == CheckState.UNAVAILABLE }) {
            Text(stringResource(R.string.result_no_threat_lists), style = MaterialTheme.typography.bodyMedium)
            addKey?.invoke()
        }
        if (score == null) {
            val reason = when {
                checks.any { it.flag == Check.FLAG_SHORTENER } -> R.string.result_no_score_shortener
                parameters == null -> R.string.result_no_score
                else -> R.string.result_no_score_custom
            }
            Text(stringResource(reason), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        val settings = ScoreSettings.decode(parameters)
        val coverage = ScoreCalculator.coverage(checks, settings)
        Text(
            pluralStringResource(R.plurals.result_basis, coverage.total, coverage.available, coverage.total),
            style = MaterialTheme.typography.bodyMedium,
        )
        ScoreCalculator.raisedTo(checks, settings, imitation)?.let {
            Text(stringResource(R.string.score_raised, it), style = MaterialTheme.typography.bodyMedium)
        }
        ScoreCalculator.cap(checks, settings, imitation = imitation)?.let { cap ->
            Text(stringResource(ScoreCapText.of(cap), cap.limit), style = MaterialTheme.typography.bodyMedium)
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

@Composable
private fun ResultPreview(theme: ThemePref, score: Int) {
    val progress = AnalysisProgress(
        target = "example.com",
        type = TargetType.DOMAIN,
        completed = listOf(Check("certificate", "SSL certificate", CheckState.OK, "Valid, expires in 90 days", "", 25, 25)),
        pending = emptyList(),
        score = score,
        finished = true,
        fromCache = false,
        analysisId = null,
    )
    FarolTheme(theme) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ResultContent(ResultUiState.Success(progress), offline = false, {}, {}, { _, _ -> })
        }
    }
}

@Preview(name = "Result, light")
@Composable
private fun ResultLightPreview() = ResultPreview(ThemePref.LIGHT, score = 92)

@Preview(name = "Result, dark")
@Composable
private fun ResultDarkPreview() = ResultPreview(ThemePref.DARK, score = 35)
