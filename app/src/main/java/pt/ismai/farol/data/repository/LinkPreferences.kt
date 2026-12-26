package pt.ismai.farol.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import pt.ismai.farol.domain.TrustedSite
import pt.ismai.farol.domain.TrustedSites

/*
 * What happens to the links tapped in other apps. It stays on the phone on purpose: each phone has
 * its own browsers, and a trusted site skips a question, so it must not arrive from elsewhere.
 */

private val TRUSTED_KEY = stringSetPreferencesKey("trusted_sites")
private val BROWSER_KEY = stringPreferencesKey("main_browser")

/** In alphabetical order. If the list cannot be read, no site is trusted. */
internal fun Context.trustedSitesFlow(): Flow<List<TrustedSite>> =
    farolDataStore.data.map { saved -> saved[TRUSTED_KEY].orEmpty().mapNotNull(TrustedSites::decode).sortedBy { it.host } }
        .catch { emit(emptyList()) }

/** Replaces what was said before about the same site. */
internal suspend fun Context.trustSite(site: TrustedSite) {
    farolDataStore.edit { it[TRUSTED_KEY] = it[TRUSTED_KEY].orEmpty().without(site.host) + TrustedSites.encode(site) }
}

internal suspend fun Context.stopTrusting(host: String) {
    farolDataStore.edit { it[TRUSTED_KEY] = it[TRUSTED_KEY].orEmpty().without(host) }
}

internal suspend fun Context.forgetTrustedSites() {
    farolDataStore.edit { it.remove(TRUSTED_KEY) }
}

private fun Set<String>.without(host: String): Set<String> =
    filterNot { TrustedSites.decode(it)?.host == host }.toSet()

/** The package of the browser Farol hands links over to first; null until the user chooses one. */
internal fun Context.mainBrowserFlow(): Flow<String?> =
    farolDataStore.data.map { it[BROWSER_KEY] }.catch { emit(null) }

internal suspend fun Context.setMainBrowser(packageName: String) {
    farolDataStore.edit { it[BROWSER_KEY] = packageName }
}
