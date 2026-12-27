package pt.ismai.farol.ui.screens.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.ismai.farol.AppContainer
import pt.ismai.farol.domain.ApiKeyRepository
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthException
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.ScoreSettingsRepository
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.work.DailyCheckJob

sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    /** [session] decides whether the account section is shown. */
    data class Ready(
        val theme: ThemePref,
        val timeoutSeconds: Int,
        val session: AuthSession,
        val dailyCheck: Boolean,
        /** Only whether there is a key: its value never reaches the screen. Null while it is not known. */
        val hasVirusTotalKey: Boolean? = null,
    ) : SettingsUiState
}

/** How the last change of the VirusTotal key ended. */
enum class KeyChange { SAVED, REMOVED, FAILED }

/** What the daily check row shows. [blocked]: notifications are off, so explain and offer the settings. */
data class DailyCheckView(val checked: Boolean, val blocked: Boolean)

/**
 * [saved]: the stored choice, which the switch always shows so it can be turned off.
 * [notificationsAllowed]: favoriteAlertsAllowed. [askedAndDenied]: the
 * user just refused the permission. Without notifications nothing is checked: the explanation
 * appears once the user wants the check on.
 */
fun dailyCheckView(saved: Boolean, notificationsAllowed: Boolean, askedAndDenied: Boolean): DailyCheckView =
    DailyCheckView(
        checked = saved,
        blocked = !notificationsAllowed && (saved || askedAndDenied),
    )

/** Timeout options offered to the user, in seconds. */
val TIMEOUT_OPTIONS_SECONDS = listOf(5, 10, 20, 30)

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val auth: AuthRepository,
    private val dailyCheck: DailyCheckJob,
    private val apiKeys: ApiKeyRepository,
    private val scoreSettings: ScoreSettingsRepository? = null,
    /** One value each time the server refuses to save something in the account. */
    private val saveFailures: Flow<Unit> = emptyFlow(),
) : ViewModel() {
    val state: StateFlow<SettingsUiState> =
        combine(settings.theme, settings.timeoutSeconds, auth.session, settings.dailyCheck, apiKeys.virusTotalKey) {
                theme, timeout, session, daily, key ->
            SettingsUiState.Ready(theme, timeout, session, daily, key?.isNotEmpty()) as SettingsUiState
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS), SettingsUiState.Loading)

    private val errorHandler = CoroutineExceptionHandler { _, error ->
        Log.e("Farol", "Error in settings", error)
    }

    private val _keyChange = MutableStateFlow<KeyChange?>(null)
    val keyChange: StateFlow<KeyChange?> = _keyChange.asStateFlow()

    private val _accountError = MutableStateFlow<AuthError?>(null)
    val accountError: StateFlow<AuthError?> = _accountError.asStateFlow()

    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    init {
        // A deletion started by a screen that is gone is still shown by this one.
        viewModelScope.launch(errorHandler) {
            auth.deletionState.collect {
                _deleting.value = it.running
                _accountError.value = it.error
            }
        }
        // The server answers after the change is shown, without saying what it refused.
        viewModelScope.launch(errorHandler) {
            saveFailures.collect { if (_keyChange.value != null) _keyChange.value = KeyChange.FAILED }
        }
    }

    /** The daily check belongs to the account: the next one to sign in on this device must not inherit it. */
    fun signOut() {
        viewModelScope.launch(errorHandler) {
            try {
                turnOffDailyCheck()
                scoreSettings?.forgetScoreSettings()
            } finally {
                auth.signOut()
            }
        }
    }

    /** [password] lives only in the dialog and in this call: it is never saved. */
    fun deleteAccount(password: String) {
        if (_deleting.value) return
        _deleting.value = true
        viewModelScope.launch(errorHandler) {
            try {
                // Not cancellable: the deletion ends the session, which can close this screen first.
                withContext(NonCancellable) {
                    val failure = auth.deleteAccount(password).exceptionOrNull()
                    _accountError.value = failure?.let { (it as? AuthException)?.error ?: AuthError.UNKNOWN }
                    if (failure == null) {
                        turnOffDailyCheck()
                        scoreSettings?.forgetScoreSettings()
                    }
                }
            } finally {
                _deleting.value = false
            }
        }
    }

    /** Job and setting. Not cancellable: the screen may close right after the session ends. */
    private suspend fun turnOffDailyCheck() = withContext(NonCancellable) {
        dailyCheck.disable()
        settings.setDailyCheck(false)
    }

    private val _confirmationSent = MutableStateFlow(false)
    val confirmationSent: StateFlow<Boolean> = _confirmationSent.asStateFlow()

    fun sendConfirmation() {
        dismissAccountError()
        viewModelScope.launch(errorHandler) {
            val failure = auth.sendConfirmation().exceptionOrNull()
            _confirmationSent.value = failure == null
            _accountError.value = failure?.let { (it as? AuthException)?.error ?: AuthError.UNKNOWN }
        }
    }

    /** The link is opened outside Farol: asked again each time the user comes back. */
    fun refreshConfirmation() {
        viewModelScope.launch(errorHandler) { auth.refreshConfirmation() }
    }

    fun dismissAccountError() {
        auth.dismissDeletionError()
        _accountError.value = null
    }

    fun chooseTheme(theme: ThemePref) {
        viewModelScope.launch(errorHandler) { settings.setTheme(theme) }
    }

    /** Saves the choice and starts or stops the background job; the caller asks for the notification permission first. */
    fun chooseDailyCheck(enabled: Boolean) {
        viewModelScope.launch(errorHandler) {
            settings.setDailyCheck(enabled)
            if (enabled) dailyCheck.enable() else dailyCheck.disable()
        }
    }

    /** A blank key removes the saved one. */
    fun saveVirusTotalKey(key: String) {
        viewModelScope.launch(errorHandler) {
            _keyChange.value = if (key.isBlank()) KeyChange.REMOVED else KeyChange.SAVED
            try {
                apiKeys.setVirusTotalKey(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _keyChange.value = KeyChange.FAILED
                throw e
            }
        }
    }

    /** The user starts another change: what is said about the last one is no longer news. */
    fun forgetKeyChange() {
        _keyChange.value = null
    }

    fun chooseTimeout(seconds: Int) {
        viewModelScope.launch(errorHandler) { settings.setTimeout(seconds) }
    }

    companion object {
        private const val SUBSCRIPTION_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer { SettingsViewModel(
                    container.settings, container.auth, container.dailyCheck, container.apiKeys,
                    container.scoreSettings, container.analysisRepository.saveFailures,
                )
            }
        }
    }
}
