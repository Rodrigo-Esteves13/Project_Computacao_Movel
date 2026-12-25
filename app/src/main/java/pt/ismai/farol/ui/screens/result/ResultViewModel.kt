package pt.ismai.farol.ui.screens.result

import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.ismai.farol.R
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.VerdictLevels
import pt.ismai.farol.domain.reportText
import pt.ismai.farol.ui.screens.common.messageRes
import pt.ismai.farol.domain.Texts

sealed interface ResultUiState {
    data object Loading : ResultUiState
    data class Success(val progress: AnalysisProgress) : ResultUiState
    data class Error(@StringRes val message: Int) : ResultUiState
}

class ResultViewModel(
    private val repository: AnalysisRepository,
    private val target: String,
    private val initialAnalysisId: Long,
    private val savedState: SavedStateHandle,
    offlineChanges: Flow<Boolean> = flowOf(false),
    virusTotalKey: Flow<Boolean> = flowOf(false),
) : ViewModel() {
    private val _state = MutableStateFlow<ResultUiState>(ResultUiState.Loading)
    val state: StateFlow<ResultUiState> = _state.asStateFlow()

    /** A favorite state that cannot be read shows as "not a favorite" instead of crashing the screen. */
    val isFavorite: StateFlow<Boolean> = repository.isFavorite(target)
        .catch { emit(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), false)

    /** true while the device has no internet: saved data is then labelled and cannot be refreshed. */
    val offline: StateFlow<Boolean> = offlineChanges
        .catch { emit(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), false)

    /** Whether the user saved a VirusTotal key. true until known, so the offer to add one never flashes. */
    val hasVirusTotalKey: StateFlow<Boolean> = virusTotalKey
        .catch { emit(true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), true)

    private val handler = CoroutineExceptionHandler { _, error ->
        Log.e(TAG, "Unhandled error", error)
        _state.value = ResultUiState.Error(error.messageRes())
    }
    private var job: Job? = null
    private var analysisDate = System.currentTimeMillis()

    init {
        retry()
    }

    /**
     * After "Re-analyze" the screen no longer shows the saved analysis: the flag in the saved state
     * keeps a screen rebuilt after process death from reopening the old one (the new one is then
     * read from the cache).
     */
    fun retry() {
        val reanalyzed = savedState[KEY_REANALYZED] ?: false
        if (initialAnalysisId >= 0 && !reanalyzed) loadSaved() else analyze(force = false)
    }

    fun reanalyze() {
        savedState[KEY_REANALYZED] = true
        analyze(force = true)
    }

    /** Sets the opposite of what the star shows: two quick taps both ask for the same value. */
    fun toggleFavorite() {
        viewModelScope.launch(handler) { repository.setFavorite(target, !isFavorite.value) }
    }

    /** Report text to share, or null if there is no result yet. */
    fun report(texts: Texts, levels: VerdictLevels = VerdictLevels.DEFAULT): String? {
        val progress = (_state.value as? ResultUiState.Success)?.progress?.takeIf { it.finished } ?: return null
        val result = AnalysisResult(
            target, progress.type, progress.completed, progress.score, analysisDate, progress.analysisId ?: 0,
            progress.scoreSettings,
        )
        return reportText(result, texts, levels)
    }

    private fun analyze(force: Boolean) {
        job?.cancel()
        _state.value = ResultUiState.Loading
        job = viewModelScope.launch(handler) {
            repository.analyze(target, force)
                .catch { _state.value = ResultUiState.Error(it.messageRes()) }
                .collect { progress ->
                    // Cached analyses keep the date they were performed.
                    if (progress.finished) analysisDate = progress.date ?: System.currentTimeMillis()
                    _state.value = ResultUiState.Success(progress)
                }
        }
    }

    private fun loadSaved() {
        job?.cancel()
        _state.value = ResultUiState.Loading
        job = viewModelScope.launch(handler) {
            val saved = repository.getAnalysis(initialAnalysisId)
            _state.value = if (saved == null) {
                ResultUiState.Error(R.string.result_not_found)
            } else {
                analysisDate = saved.date
                ResultUiState.Success(saved.asProgress())
            }
        }
    }

    companion object {
        private const val TAG = "Farol"
        private const val SHARING_TIMEOUT_MS = 5_000L
        private const val KEY_REANALYZED = "reanalyzed"

        fun factory(
            repository: AnalysisRepository,
            target: String,
            analysisId: Long,
            offlineChanges: Flow<Boolean>,
            virusTotalKey: Flow<Boolean> = flowOf(false),
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ResultViewModel(repository, target, analysisId, createSavedStateHandle(), offlineChanges, virusTotalKey) }
        }
    }
}

private fun AnalysisResult.asProgress() = AnalysisProgress(
    target = target,
    type = type,
    completed = checks,
    pending = emptyList(),
    score = score,
    finished = true,
    fromCache = false,
    analysisId = id,
    date = date,
    scoreSettings = scoreSettings,
)
