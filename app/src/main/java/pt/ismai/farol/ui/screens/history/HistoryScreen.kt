package pt.ismai.farol.ui.screens.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.ANALYSES_IN_HISTORY
import pt.ismai.farol.domain.ANALYSES_PER_TARGET
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.ui.components.EmptyState
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.ui.screens.common.AccountNote
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.CompactScore
import pt.ismai.farol.ui.screens.common.ConfirmDialog
import pt.ismai.farol.ui.screens.common.ErrorWithRetry
import pt.ismai.farol.ui.screens.common.formatDate
import pt.ismai.farol.ui.screens.common.readableWidth

private const val ARCHIVE_KEY = "archive"
private const val ACCOUNT_KEY = "account"
private const val LIMITS_KEY = "limits"

@Composable
fun HistoryScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenAnalysis: (analysisId: Long, target: String) -> Unit,
    /** Set when nobody is signed in: the list is then lost when the app closes. */
    onSignIn: (() -> Unit)? = null,
) {
    val vm: HistoryViewModel = viewModel(factory = HistoryViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmDeleteAll by rememberSaveable { mutableStateOf(false) }
    val hasItems = (state as? HistoryUiState.Ready)?.items?.isNotEmpty() == true
    val deleteFailed by vm.deleteFailed.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val failedMessage = stringResource(R.string.history_delete_failed)
    LaunchedEffect(deleteFailed) {
        if (deleteFailed) {
            snackbar.showSnackbar(failedMessage)
            vm.onDeleteFailedShown()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar(stringResource(R.string.history_title), onBack) {
                if (hasItems) {
                    IconButton(onClick = { confirmDeleteAll = true }) {
                        Icon(Icons.Filled.DeleteSweep, stringResource(R.string.history_delete_all))
                    }
                }
            }
        },
    ) { padding ->
        HistoryBody(state, Modifier.padding(padding).readableWidth(), onOpenAnalysis, vm::delete, vm::retry, onSignIn)
    }
    if (confirmDeleteAll) {
        DeleteAllDialog(
            onConfirm = {
                vm.deleteAll()
                confirmDeleteAll = false
            },
            onCancel = { confirmDeleteAll = false },
        )
    }
}

@Composable
internal fun HistoryBody(
    state: HistoryUiState,
    modifier: Modifier,
    onOpen: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onRetry: () -> Unit = {},
    onSignIn: (() -> Unit)? = null,
) {
    var showArchived by rememberSaveable { mutableStateOf(false) }
    // Held here, not by the list item: an item that is not composed would lose the open dialog.
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    when (state) {
        HistoryUiState.Loading -> Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        is HistoryUiState.Error -> ErrorWithRetry(state.message, onRetry, modifier.padding(horizontal = 16.dp))
        is HistoryUiState.Ready -> if (state.items.isEmpty()) {
            if (onSignIn == null) {
                EmptyState(Icons.Filled.History, stringResource(R.string.history_empty), modifier)
            } else {
                Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    AccountNote(R.string.history_account_text, onSignIn, Modifier.padding(16.dp))
                    EmptyState(Icons.Filled.History, stringResource(R.string.history_empty))
                }
            }
        } else {
            LazyColumn(
                modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                onSignIn?.let { item(key = ACCOUNT_KEY) { AccountNote(R.string.history_account_text, it) } }
                items(state.recent, key = { it.id }) { item ->
                    HistoryItem(item, { onOpen(item.id, item.target) }, { deletingId = item.id })
                }
                if (state.archived.isNotEmpty()) {
                    item(key = ARCHIVE_KEY) {
                        ArchiveHeader(state.archived.size, showArchived) { showArchived = !showArchived }
                    }
                }
                item(key = LIMITS_KEY) {
                    Text(
                        stringResource(R.string.history_limits, ANALYSES_IN_HISTORY, ANALYSES_PER_TARGET),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (showArchived) {
                    items(state.archived, key = { it.id }) { item ->
                        HistoryItem(item, { onOpen(item.id, item.target) }, { deletingId = item.id })
                    }
                }
            }
        }
    }
    (state as? HistoryUiState.Ready)?.items?.firstOrNull { it.id == deletingId }?.let { item ->
        ConfirmDialog(
            title = R.string.confirm_delete_analysis,
            target = item.target,
            onConfirm = {
                deletingId = null
                onDelete(item.id)
            },
            onCancel = { deletingId = null },
        )
    }
}

/** Opens and closes the area with the analyses older than the recent ones. */
@Composable
private fun ArchiveHeader(count: Int, open: Boolean, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        OutlinedButton(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            Text(
                stringResource(if (open) R.string.history_archive_hide else R.string.history_archive_show, count),
                Modifier.padding(start = 8.dp),
            )
        }
        if (open) {
            Text(
                stringResource(R.string.history_archive_note, RECENT_ANALYSES),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun HistoryItem(item: AnalysisSummary, onOpen: () -> Unit, onDelete: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth().neonEdge()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.target, style = MaterialTheme.typography.titleMedium)
                Text(formatDate(item.date), style = MaterialTheme.typography.bodyMedium)
            }
            CompactScore(item.score)
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.history_delete_one, item.target))
            }
        }
    }
}

@Composable
private fun DeleteAllDialog(onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.history_dialog_title)) },
        text = { Text(stringResource(R.string.history_dialog_text), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.history_dialog_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.history_dialog_cancel)) }
        },
    )
}
