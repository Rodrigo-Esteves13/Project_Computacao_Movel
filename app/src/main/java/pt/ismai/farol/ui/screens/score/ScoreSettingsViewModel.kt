package pt.ismai.farol.ui.screens.score

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import kotlin.coroutines.cancellation.CancellationException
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
import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.ScoreSettingsRepository

/** Holds the editable draft and saved score settings for [ScoreSettingsScreen]. */
class ScoreSettingsViewModel(
    private val repository: ScoreSettingsRepository,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val _draft = MutableStateFlow(ScoreSettings.RECOMMENDED)
    val draft: StateFlow<ScoreSettings> = _draft.asStateFlow()

    private val _saved = MutableStateFlow<ScoreSettings?>(null)
    val saved: StateFlow<ScoreSettings?> = _saved.asStateFlow()

    private val _savedTick = MutableStateFlow(0)
    val savedTick: StateFlow<Int> = _savedTick.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    private var lastMovedWeightId: String? = null
    private var saving = false

    private val errorHandler = CoroutineExceptionHandler { _, error ->
        Log.e(TAG, "Error in score settings", error)
    }

    init {
        viewModelScope.launch(errorHandler) {
            val initial = repository.scoreSettings.first()
            _saved.value = initial
            _draft.value = restoredDraft() ?: initial
        }
    }

    fun setWeight(id: String, value: Int) {
        lastMovedWeightId = id
        edit { it.withWeight(id, value) }
    }

    fun setCap(id: String, value: Int) {
        edit { it.withCap(id, value) }
    }

    fun setRule(rule: ScoreRule, value: Int) = edit { it.copy(rules = it.rules.with(rule, value)) }

    fun setPorts(ports: Set<Int>) = edit { it.copy(rules = it.rules.copy(ports = ports)) }

    fun setLimitsOn(on: Boolean) = edit { it.copy(rules = it.rules.copy(limitsOn = on)) }

    fun applyPreset(preset: ScoreSettings) {
        lastMovedWeightId = null
        edit { preset }
    }

    fun rebalance() {
        edit { it.rebalanced(keep = lastMovedWeightId) }
    }

    /** The message was shown: without this a rotation would announce the same save again. */
    fun onSavedShown() {
        _savedTick.value = 0
    }

    fun onSaveFailedShown() {
        _saveFailed.value = false
    }

    /** Unsaved changes survive process death. Not [ScoreSettings.encode]: a total other than 100 counts. */
    private fun edit(change: (ScoreSettings) -> ScoreSettings) {
        _draft.update(change)
        val draft = _draft.value
        savedState[KEY_DRAFT] = if (draft == _saved.value) null else draft.toNumbers()
    }

    private fun restoredDraft(): ScoreSettings? {
        val v = savedState.get<IntArray>(KEY_DRAFT) ?: return null
        return ScoreSettings.ofNumbers(v.toList())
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
                if (_draft.value == current) savedState[KEY_DRAFT] = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Score settings not saved", error)
                _saveFailed.value = true
            } finally {
                saving = false
            }
        }
    }

    companion object {
        private const val TAG = "Farol"
        private const val KEY_DRAFT = "draft"

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { ScoreSettingsViewModel(container.scoreSettings, createSavedStateHandle()) }
        }
    }
}
