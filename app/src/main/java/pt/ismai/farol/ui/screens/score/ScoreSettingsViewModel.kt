package pt.ismai.farol.ui.screens.score

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.ismai.farol.AppContainer
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.ScoreSettingsRepository

/** Holds the editable draft and saved score settings for [ScoreSettingsScreen]. */
class ScoreSettingsViewModel(
    private val repository: ScoreSettingsRepository,
) : ViewModel() {
    private val _draft = MutableStateFlow(ScoreSettings.RECOMMENDED)
    val draft: StateFlow<ScoreSettings> = _draft.asStateFlow()

    private val _saved = MutableStateFlow<ScoreSettings?>(null)
    val saved: StateFlow<ScoreSettings?> = _saved.asStateFlow()

    private val _savedTick = MutableStateFlow(0)
    val savedTick: StateFlow<Int> = _savedTick.asStateFlow()

    private var lastMovedWeightId: String? = null
    private var saving = false

    private val errorHandler = CoroutineExceptionHandler { _, error ->
        Log.e(TAG, "Error in score settings", error)
    }

    init {
        viewModelScope.launch(errorHandler) {
            val initial = repository.scoreSettings.first()
            _saved.value = initial
            _draft.value = initial
        }
    }

    fun setWeight(id: String, value: Int) {
        lastMovedWeightId = id
        _draft.update { it.withWeight(id, value) }
    }

    fun setCap(id: String, value: Int) {
        _draft.update { it.withCap(id, value) }
    }

    fun applyPreset(preset: ScoreSettings) {
        lastMovedWeightId = null
        _draft.value = preset
    }

    fun rebalance() {
        _draft.update { it.rebalanced(keep = lastMovedWeightId) }
    }

    fun save() {
        val current = _draft.value
        val savedValue = _saved.value
        if (saving || savedValue == null || !current.isValid || current == savedValue) return
        saving = true
        viewModelScope.launch(errorHandler) {
            try {
                repository.setScoreSettings(current)
                _saved.value = current
                _savedTick.update { it + 1 }
            } finally {
                saving = false
            }
        }
    }

    companion object {
        private const val TAG = "Farol"

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { ScoreSettingsViewModel(container.scoreSettings) }
        }
    }
}
