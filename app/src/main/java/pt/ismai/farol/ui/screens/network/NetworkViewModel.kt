package pt.ismai.farol.ui.screens.network

import pt.ismai.farol.domain.model.CveDetails
import kotlinx.coroutines.Job
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.ismai.farol.AppContainer
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.ui.screens.common.messageRes

sealed interface NetworkUiState {
    data object Initial : NetworkUiState
    data object Loading : NetworkUiState
    data class Success(val result: NetworkResult) : NetworkUiState
    data class Error(@StringRes val message: Int) : NetworkUiState
}

sealed interface CveUiState {
    data object Hidden : CveUiState
    data class Loading(val id: String) : CveUiState
    /** [details] is null if the database does not know the CVE. */
    data class Loaded(val id: String, val details: CveDetails?) : CveUiState
    data class Error(val id: String, @StringRes val message: Int) : CveUiState
}

class NetworkViewModel(private val repository: AnalysisRepository) : ViewModel() {
    private val _state = MutableStateFlow<NetworkUiState>(NetworkUiState.Initial)
    val state: StateFlow<NetworkUiState> = _state.asStateFlow()

    private val _cve = MutableStateFlow<CveUiState>(CveUiState.Hidden)
    val cve: StateFlow<CveUiState> = _cve.asStateFlow()
    private var cveJob: Job? = null

    fun check() = load { repository.myNetwork() }

    fun lookUp(input: String) = load { repository.lookUpAddress(input) }

    /** What "Try again" repeats: the last check or lookup that was started. */
    private var lastRequest: (suspend () -> NetworkResult)? = null

    fun retry() {
        lastRequest?.let { load(it) }
    }

    private fun load(request: suspend () -> NetworkResult) {
        if (_state.value is NetworkUiState.Loading) return
        lastRequest = request
        _state.value = NetworkUiState.Loading
        val errors = CoroutineExceptionHandler { _, error ->
            _state.value = NetworkUiState.Error(error.messageRes())
        }
        viewModelScope.launch(errors) { _state.value = NetworkUiState.Success(request()) }
    }

    fun openCve(id: String) {
        cveJob?.cancel()
        _cve.value = CveUiState.Loading(id)
        val errors = CoroutineExceptionHandler { _, error ->
            _cve.value = CveUiState.Error(id, error.messageRes())
        }
        cveJob = viewModelScope.launch(errors) {
            _cve.value = CveUiState.Loaded(id, repository.cveDetails(id))
        }
    }

    fun closeCve() {
        cveJob?.cancel()
        _cve.value = CveUiState.Hidden
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer { NetworkViewModel(container.analysisRepository) }
        }
    }
}
