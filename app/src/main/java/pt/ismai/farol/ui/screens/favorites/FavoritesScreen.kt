package pt.ismai.farol.ui.screens.favorites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.ui.components.EmptyState
import pt.ismai.farol.ui.components.SearchField
import pt.ismai.farol.ui.components.color
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.ui.screens.common.AccountNote
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.CompactScore
import pt.ismai.farol.ui.screens.common.ConfirmDialog
import pt.ismai.farol.ui.screens.common.ErrorWithRetry
import pt.ismai.farol.ui.screens.common.readableWidth

private const val SHORT_SCREEN_DP = 450

@Composable
fun FavoritesScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpen: (target: String) -> Unit,
    /** Set when nobody is signed in: favorites need an account. */
    onSignIn: (() -> Unit)? = null,
) {
    if (onSignIn != null) {
        Scaffold(topBar = { BackTopBar(stringResource(R.string.favorites_title), onBack) }) { padding ->
            Column(Modifier.padding(padding).readableWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                AccountNote(R.string.favorites_account_text, onSignIn)
            }
        }
        return
    }
    val vm: FavoritesViewModel = viewModel(factory = FavoritesViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val addField by vm.addField.collectAsStateWithLifecycle()
    val recheckState by vm.recheckState.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar(stringResource(R.string.favorites_title), onBack) }) { padding ->
        val header: @Composable () -> Unit = {
            Column {
                AddForm(addField, vm::changeInput, vm::add)
                RecheckBar(
                    recheckState = recheckState,
                    active = (state as? FavoritesUiState.Ready)?.items?.isNotEmpty() == true,
                    onRecheck = vm::recheck,
                )
            }
        }
        // On a short screen (landscape) a fixed header would leave no room for the list.
        val short = LocalConfiguration.current.screenHeightDp < SHORT_SCREEN_DP
        Column(Modifier.padding(padding).readableWidth().padding(horizontal = 16.dp)) {
            if (!short) header()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                FavoritesBody(state, onOpen, vm::remove, vm::retry, header.takeIf { short })
            }
        }
    }
}

@Composable
private fun AddForm(addField: AddFieldState, onChange: (String) -> Unit, onAdd: () -> Unit) {
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchField(
            value = addField.input,
            onChange = onChange,
            onSearch = onAdd,
            modifier = Modifier.weight(1f),
            error = addField.error?.let { stringResource(it) },
        )
        Button(onClick = onAdd, modifier = Modifier.padding(top = 12.dp)) {
            Text(stringResource(R.string.favorites_add))
        }
    }
}

@Composable
private fun RecheckBar(recheckState: RecheckState, active: Boolean, onRecheck: () -> Unit) {
    val running = recheckState as? RecheckState.Running
    Button(
        onClick = onRecheck,
        enabled = active && running == null,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) { Text(stringResource(R.string.favorites_recheck)) }
    if (running != null) RecheckProgress(running)
    if (recheckState is RecheckState.Failed) {
        Text(
            stringResource(recheckState.message),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun RecheckProgress(r: RecheckState.Running) {
    val text = r.current?.let { stringResource(R.string.favorites_progress, r.done, r.total, it) }
        ?: stringResource(R.string.favorites_progress_start)
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(
            progress = { if (r.total > 0) r.done.toFloat() / r.total else 0f },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

@Composable
private fun FavoritesBody(
    state: FavoritesUiState,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRetry: () -> Unit,
    header: (@Composable () -> Unit)?,
) {
    // Held here, not by the list item: an item that is not composed would lose the open dialog.
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val list = (state as? FavoritesUiState.Ready)?.items.orEmpty()
    if (list.isNotEmpty()) {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            header?.let { item { it() } }
            items(list, key = { it.target }) { info ->
                FavoriteItem(info, { onOpen(info.target) }, { removing = info.target })
            }
        }
    } else {
        Column(if (header != null) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
            header?.invoke()
            when (state) {
                FavoritesUiState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                is FavoritesUiState.Error -> ErrorWithRetry(state.message, onRetry)
                is FavoritesUiState.Ready -> EmptyState(Icons.Filled.StarBorder, stringResource(R.string.favorites_empty))
            }
        }
    }
    removing?.takeIf { target -> list.any { it.target == target } }?.let { target ->
        ConfirmDialog(
            title = R.string.confirm_remove_favorite,
            target = target,
            onConfirm = {
                removing = null
                onRemove(target)
            },
            onCancel = { removing = null },
            confirmLabel = R.string.favorites_remove_confirm,
        )
    }
}

@Composable
private fun FavoriteItem(info: FavoriteInfo, onOpen: () -> Unit, onRemove: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth().neonEdge()) {
        Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CompactScore(info.score)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(info.target, style = MaterialTheme.typography.titleMedium)
                ChangeDetail(info)
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.favorites_remove, info.target))
            }
        }
    }
}

@Composable
private fun ChangeDetail(info: FavoriteInfo) {
    val previous = info.previousScore
    val current = info.score
    if (previous != null && current != null && previous != current) {
        // Green when the site got better, red when it got worse.
        Text(
            stringResource(R.string.favorites_score_change, previous, current),
            color = if (current > previous) CheckState.OK.color() else CheckState.FAIL.color(),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (info.changed) {
        val what = info.changedChecks.takeIf { it.isNotEmpty() }?.joinToString(", ")
        Text(
            if (what != null) stringResource(R.string.favorites_changed_checks, what) else stringResource(R.string.favorites_changed),
            color = CheckState.WARNING.color(),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
