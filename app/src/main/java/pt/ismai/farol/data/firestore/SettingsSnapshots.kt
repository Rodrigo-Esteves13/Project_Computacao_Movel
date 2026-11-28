package pt.ismai.farol.data.firestore

import pt.ismai.farol.data.repository.SyncedSettings

/**
 * Reads the successive snapshots of one account's settings document. A document that is missing
 * from the start means a new account, which receives this device's settings. One that disappears
 * after having existed was deleted (the account is being erased) and must not be written again.
 */
internal class SettingsSnapshots {
    private var existed = false

    sealed interface Answer {
        data class Saved(val settings: SyncedSettings) : Answer
        data object NewAccount : Answer
        data object Ignore : Answer
    }

    fun read(exists: Boolean, fromCache: Boolean, data: Map<String, Any?>): Answer = when {
        exists -> {
            existed = true
            Answer.Saved(SettingsMapper.fromMap(data))
        }
        // "Missing" only counts when the server said so, not when the local cache is still empty.
        fromCache || existed -> Answer.Ignore
        else -> Answer.NewAccount
    }
}
