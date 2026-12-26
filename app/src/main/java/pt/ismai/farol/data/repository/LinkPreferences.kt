package pt.ismai.farol.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** It stays on the phone on purpose, not in the account: each phone has its own browsers. */
private val BROWSER_KEY = stringPreferencesKey("main_browser")

/** The package of the browser Farol hands links over to first; null until the user chooses one. */
internal fun Context.mainBrowserFlow(): Flow<String?> =
    farolDataStore.data.map { it[BROWSER_KEY] }.catch { emit(null) }

internal suspend fun Context.setMainBrowser(packageName: String) {
    farolDataStore.edit { it[BROWSER_KEY] = packageName }
}
