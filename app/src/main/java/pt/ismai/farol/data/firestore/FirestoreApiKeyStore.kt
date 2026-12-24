package pt.ismai.farol.data.firestore

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.retryWhen
import pt.ismai.farol.domain.ApiKeyRepository
import pt.ismai.farol.domain.cleanApiKey

private const val TAG = "FirestoreApiKey"
private const val DOCUMENT = "virustotal"
private const val FIELD_KEY = "key"
private const val RETRY_MS = 30_000L

/**
 * The user's own VirusTotal key, in users/{uid}/settings/virustotal. Only the owner reads and writes
 * it; Firestore's cache keeps it available offline. It is never written to the log.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FirestoreApiKeyStore(
    private val db: FirebaseFirestore,
    /** The signed-in account's uid, or null when nobody is signed in. */
    private val uid: Flow<String?>,
    /** Called when the server refuses a save. */
    private val onRefused: () -> Unit,
    /** The account being deleted, if any: nothing new is written for it. */
    private val erasing: () -> String?,
) : ApiKeyRepository {

    private fun document(uid: String) = db.collection(USERS).document(uid).collection(SETTINGS).document(DOCUMENT)

    override val virusTotalKey: Flow<String?> = uid.flatMapLatest { id ->
        if (id == null) flowOf<String?>("") else flow<String?> {
            // Not loaded yet: the previous account's key must not be used for this one.
            emit(null)
            keyOf(id).collect { emit(it) }
        }
    }

    private fun keyOf(id: String): Flow<String> = callbackFlow {
        val registration = document(id).addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Listener failed", error)
                close(error)
            } else if (snapshot != null) {
                trySend(cleanApiKey(snapshot.getString(FIELD_KEY).orEmpty()))
            }
        }
        awaitClose { registration.remove() }
    }.retryWhen { _, _ ->
        delay(RETRY_MS)
        true
    }

    /** A blank key removes the saved one. Not awaited: offline, Firestore sends it later. */
    override suspend fun setVirusTotalKey(key: String) {
        val owner = uid.first() ?: return
        if (owner == erasing()) return
        val clean = cleanApiKey(key)
        val task = if (clean.isEmpty()) document(owner).delete() else document(owner).set(mapOf(FIELD_KEY to clean))
        task.addOnFailureListener {
            Log.w(TAG, "Could not save the key", it)
            onRefused()
        }
    }
}
