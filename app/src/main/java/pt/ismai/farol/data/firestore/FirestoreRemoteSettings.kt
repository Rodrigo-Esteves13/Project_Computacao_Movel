package pt.ismai.farol.data.firestore

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.retryWhen
import pt.ismai.farol.data.repository.RemoteSettings
import pt.ismai.farol.data.repository.SyncedSettings

private const val TAG = "FirestoreSettings"
internal const val SETTINGS = "settings"
private const val PREFERENCES = "preferences"
private const val RETRY_MS = 30_000L

/**
 * The settings that follow the account (theme, timeout, score parameters and trusted sites), in users/{uid}/settings/preferences.
 * The security rules already cover this path: only the owner reads and writes it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FirestoreRemoteSettings(
    private val db: FirebaseFirestore,
    /** The signed-in account's uid, or null when nobody is signed in. */
    private val uid: Flow<String?>,
    /** Called when the server refuses a save. */
    private val onRefused: () -> Unit,
    /** The account being deleted, if any: nothing new is written for it. */
    private val erasing: () -> String?,
) : RemoteSettings {

    private fun document(uid: String) = db.collection(USERS).document(uid).collection(SETTINGS).document(PREFERENCES)

    override fun observe(): Flow<SyncedSettings?> = uid.flatMapLatest { id ->
        if (id == null) emptyFlow() else callbackFlow {
            val snapshots = SettingsSnapshots()
            // With metadata changes: a server that confirms "no document" changes nothing else.
            val registration = document(id).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                when {
                    error != null -> {
                        Log.w(TAG, "Listener failed", error)
                        close(error)
                    }
                    snapshot == null -> Unit
                    else -> {
                        val answer = snapshots.read(snapshot.exists(), snapshot.metadata.isFromCache, snapshot.data.orEmpty())
                        when (answer) {
                            is SettingsSnapshots.Answer.Saved -> trySend(answer.settings)
                            SettingsSnapshots.Answer.NewAccount -> trySend(null)
                            SettingsSnapshots.Answer.Ignore -> Unit
                        }
                    }
                }
            }
            awaitClose { registration.remove() }
        }.retryWhen { _, _ ->
            // A failed listener is dead: subscribe again after a while.
            delay(RETRY_MS)
            true
        }
    }

    /** Not awaited: offline, Firestore keeps the write and sends it when the network returns. */
    override suspend fun save(settings: SyncedSettings) {
        val owner = uid.first() ?: return
        if (owner == erasing()) return
        document(owner).set(SettingsMapper.toMap(settings), SetOptions.merge())
            .addOnFailureListener {
                Log.w(TAG, "Could not save the settings", it)
                onRefused()
            }
    }
}
