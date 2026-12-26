package pt.ismai.farol.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import pt.ismai.farol.data.remote.TIMEOUT_DEFAULT_S
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.ScoreSettingsRepository
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.TrustedSite
import pt.ismai.farol.domain.TrustedSites
import pt.ismai.farol.domain.TrustedSitesRepository
import pt.ismai.farol.domain.model.ThemePref

internal const val TIMEOUT_MIN_S = 1
internal const val TIMEOUT_MAX_S = 120

internal val Context.farolDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** The settings that follow the account. A null field means "not set". */
data class SyncedSettings(
    val theme: ThemePref?,
    val timeoutSeconds: Int?,
    val score: ScoreSettings? = null,
    /** Empty is a list too: the user removed the last site. */
    val trusted: List<TrustedSite>? = null,
)

/** The account's copy of [SyncedSettings] in the cloud. */
internal interface RemoteSettings {
    /** The saved settings; null when the account has none yet; nothing while nobody is signed in. */
    fun observe(): Flow<SyncedSettings?>

    suspend fun save(settings: SyncedSettings)
}

/**
 * Settings live in DataStore on the device, so they work offline, before sign-in and at start-up
 * (the theme is needed before the first screen). Theme and timeout are also kept in the account
 * (with the score parameters and the trusted sites) when [remote] is given, so they follow the user to another device. The daily check stays on the
 * device on purpose: the background job and the notification permission belong to each phone.
 */
class SettingsRepositoryImpl internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val remote: RemoteSettings?,
) : SettingsRepository, ScoreSettingsRepository, TrustedSitesRepository {
    constructor(dataStore: DataStore<Preferences>) : this(dataStore, null)

    private val themeKey = stringPreferencesKey("theme")
    private val timeoutKey = intPreferencesKey("timeout_s")
    private val dailyCheckKey = booleanPreferencesKey("daily_check")

    private val scoreKey = stringPreferencesKey("score_settings")
    private val trustedKey = stringPreferencesKey("trusted_sites")

    private val prefs: Flow<Preferences> = dataStore.data.catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }

    override val theme: Flow<ThemePref> = prefs.map { it.currentTheme() }

    override val timeoutSeconds: Flow<Int> = prefs.map { it.currentTimeout() }

    override val dailyCheck: Flow<Boolean> = prefs.map { it[dailyCheckKey] ?: false }

    override val scoreSettings: Flow<ScoreSettings> = prefs.map { it.currentScore() ?: ScoreSettings.RECOMMENDED }

    override suspend fun setScoreSettings(settings: ScoreSettings) {
        if (!settings.isValid) return
        dataStore.edit { it[scoreKey] = settings.encode() }
        remote?.save(SyncedSettings(null, null, settings))
    }

    override suspend fun forgetScoreSettings() {
        dataStore.edit { it.remove(scoreKey) }
    }

    override val trustedSites: Flow<List<TrustedSite>> = prefs.map { p -> p.currentTrusted().orEmpty().sortedBy { it.host } }

    override suspend fun trust(site: TrustedSite): Boolean = changeTrusted { sites -> sites.filter { it.host != site.host } + site }

    override suspend fun stopTrusting(host: String) {
        changeTrusted { sites -> sites.filter { it.host != host } }
    }

    private suspend fun changeTrusted(change: (List<TrustedSite>) -> List<TrustedSite>): Boolean {
        var saved: List<TrustedSite>? = null
        dataStore.edit { p ->
            val sites = change(p.currentTrusted().orEmpty())
            val text = TrustedSites.encode(sites)
            if (text.length <= TrustedSites.MAX_LENGTH) {
                p[trustedKey] = text
                saved = sites
            }
        }
        saved?.let { remote?.save(SyncedSettings(null, null, trusted = it)) }
        return saved != null
    }

    override suspend fun forgetTrustedSites() {
        dataStore.edit { it.remove(trustedKey) }
    }

    override suspend fun setTheme(theme: ThemePref) {
        dataStore.edit { it[themeKey] = theme.name }
        remote?.save(SyncedSettings(theme, null))
    }

    override suspend fun setTimeout(seconds: Int) {
        val value = seconds.coerceIn(TIMEOUT_MIN_S, TIMEOUT_MAX_S)
        dataStore.edit { it[timeoutKey] = value }
        remote?.save(SyncedSettings(null, value))
    }

    override suspend fun setDailyCheck(enabled: Boolean) {
        dataStore.edit { it[dailyCheckKey] = enabled }
    }

    /**
     * Keeps the device and the account in step; runs for as long as the app lives. The account's
     * copy wins when it exists (another device may have changed it). A new account has none, so it
     * starts from this device's settings.
     */
    suspend fun sync() {
        val cloud = remote ?: return
        cloud.observe().collect { saved ->
            if (saved == null) {
                val current = prefs.first()
                cloud.save(SyncedSettings(current.currentTheme(), current.currentTimeout(), current.currentScore(), current.currentTrusted()))
            } else {
                apply(saved)
            }
        }
    }

    private suspend fun apply(saved: SyncedSettings) {
        dataStore.edit { p ->
            // Only real changes are written, so the echo of this device's own save does nothing.
            saved.theme?.takeIf { it != p.currentTheme() }?.let { p[themeKey] = it.name }
            saved.timeoutSeconds?.takeIf { it != p.currentTimeout() }?.let { p[timeoutKey] = it }
            saved.score?.takeIf { it != p.currentScore() }?.let { p[scoreKey] = it.encode() }
            saved.trusted?.takeIf { it != p.currentTrusted() }?.let { p[trustedKey] = TrustedSites.encode(it) }
        }
    }

    private fun Preferences.currentTheme(): ThemePref =
        this[themeKey]?.let { name -> ThemePref.entries.firstOrNull { it.name == name } } ?: ThemePref.SYSTEM

    private fun Preferences.currentScore(): ScoreSettings? = ScoreSettings.decode(this[scoreKey])

    private fun Preferences.currentTrusted(): List<TrustedSite>? = this[trustedKey]?.let(TrustedSites::decode)

    private fun Preferences.currentTimeout(): Int =
        (this[timeoutKey] ?: TIMEOUT_DEFAULT_S).coerceIn(TIMEOUT_MIN_S, TIMEOUT_MAX_S)
}
