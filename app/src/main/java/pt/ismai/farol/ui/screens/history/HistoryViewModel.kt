package pt.ismai.farol.ui.screens.history

import kotlinx.coroutines.flow.asStateFlow
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.ismai.farol.AppContainer
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.ui.screens.common.messageRes

/** How many analyses the history shows before the older ones go to the archive. */
const val RECENT_ANALYSES = 15

sealed interface HistoryUiState {
    data object Loading : HistoryUiState

    /** The saved analyses could not be read; [HistoryViewModel.retry] subscribes again. */
    data class Error(@StringRes val message: Int) : HistoryUiState

    /** [items] newest first. Archiving is only how they are shown: nothing is moved or deleted. */
    data class Ready(val items: List<AnalysisSummary>) : HistoryUiState {
        val recent: List<AnalysisSummary> get() = items.take(RECENT_ANALYSES)
        val archived: List<AnalysisSummary> get() = items.drop(RECENT_ANALYSES)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(private val repository: AnalysisRepository) : ViewModel() {
    /** Each new value starts a new subscription ("Try again"). */
    private val attempt = MutableStateFlow(0)

    val state: StateFlow<HistoryUiState> = attempt
        .flatMapLatest {
            repository.history()
                .map<List<AnalysisSummary>, HistoryUiState> { list ->
                    HistoryUiState.Ready(list.sortedByDescending { it.date })
                }
                // Not on every resubscription: Loading over a shown list would lose its scroll position.
                .onStart { if (state.value is HistoryUiState.Error) emit(HistoryUiState.Loading) }
                .catch { emit(HistoryUiState.Error(it.messageRes())) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS), HistoryUiState.Loading)

    private val errorHandler = CoroutineExceptionHandler { _, error ->
        Log.e("Farol", "Error in history", error)
        _deleteFailed.value = true
    }

    private val _deleteFailed = MutableStateFlow(false)
    val deleteFailed: StateFlow<Boolean> = _deleteFailed.asStateFlow()

    fun onDeleteFailedShown() {
        _deleteFailed.value = false
    }

    fun retry() {
        attempt.value++
    }

    fun delete(id: Long) {
        viewModelScope.launch(errorHandler) { repository.deleteAnalysis(id) }
    }

    fun deleteAll() {
        viewModelScope.launch(errorHandler) { repository.clearHistory() }
    }

    companion object {
        private const val SUBSCRIPTION_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer { HistoryViewModel(container.analysisRepository) }
        }
    }
}
