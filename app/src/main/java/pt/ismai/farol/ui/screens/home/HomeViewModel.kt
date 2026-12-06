package pt.ismai.farol.ui.screens.home

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.TargetNormalizer
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.ui.screens.common.messageRes

data class HomeUi(val text: String = "", @StringRes val error: Int? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    repository: pt.ismai.farol.domain.AnalysisRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    /** The typed text survives process death (saved state). */
    private val _ui = MutableStateFlow(HomeUi(savedState[KEY_TEXT] ?: ""))
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()

    /** Each new value starts a new subscription ("Try again"). */
    private val attempt = MutableStateFlow(0)

    private val _latestError = MutableStateFlow<Int?>(null)

    /** Set when the saved analyses could not be read; shown with "Try again". */
    val latestError: StateFlow<Int?> = _latestError.asStateFlow()

    private val _latestLoaded = MutableStateFlow(false)

    /** False until the saved analyses arrive: an empty list before that does not mean there are none. */
    val latestLoaded: StateFlow<Boolean> = _latestLoaded.asStateFlow()

    val latest: StateFlow<List<AnalysisSummary>> = attempt
        .flatMapLatest {
            repository.history()
                .map { it.take(MAX_LATEST) }
                .onEach { _latestLoaded.value = true }
                .onStart { _latestError.value = null }
                .catch { error ->
                    _latestError.value = error.messageRes()
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), emptyList())

    fun retryLatest() {
        attempt.value++
    }

    fun changeText(text: String) {
        savedState[KEY_TEXT] = text
        _ui.update { HomeUi(text) }
    }

    /** Returns the normalized target, or null (and shows the error in the field) if invalid. */
    fun validate(): String? {
        val target = TargetNormalizer.parse(_ui.value.text)
        if (target == null) _ui.update { it.copy(error = R.string.home_error_invalid) }
        return target?.value
    }

    companion object {
        private const val MAX_LATEST = 5
        private const val SHARING_TIMEOUT_MS = 5_000L
        private const val KEY_TEXT = "text"

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(container.analysisRepository, createSavedStateHandle()) }
        }
    }
}
