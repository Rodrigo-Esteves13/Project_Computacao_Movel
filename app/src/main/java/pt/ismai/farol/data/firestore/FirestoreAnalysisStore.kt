package pt.ismai.farol.data.firestore

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import pt.ismai.farol.data.repository.AnalysisStore
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException

private const val TAG = "FirestoreStore"
internal const val USERS = "users"
private const val ANALYSES = "analyses"
private const val FAVORITES = "favorites"
private const val FIELD_ADDED_AT = "addedAt"
private const val FIELD_TARGET = "target"
private const val BATCH_LIMIT = 400
private const val PAGE_TIMEOUT_MS = 30_000L

private const val ID_SPREAD = 1000

/**
 * Document id of a new analysis: the date in milliseconds times 1000 plus a random 0..999, so two
 * analyses saved in the same millisecond do not overwrite each other. Still a plain number (the
 * security rules and the routes expect one), and older ids, the bare millisecond, still parse.
 */
internal fun newAnalysisId(date: Long, random: Random = Random.Default): Long =
    date * ID_SPREAD + random.nextInt(ID_SPREAD)

/**
 * Writes only go to the account that started the work, only while it is still signed in and never
 * while its data is being erased ([erasing]): that document would outlive the account.
 */
internal fun canWrite(signedIn: String?, owner: String?, erasing: String? = null): Boolean =
    signedIn != null && signedIn == owner && owner != erasing

/**
 * Runs [page], which deletes up to [pageSize] documents and returns how many, until one comes back
 * short. The time limit is for each page, so a long history does not run out of time.
 */
internal suspend fun deleteInPages(pageSize: Int, page: suspend () -> Int) {
    do {
        val deleted = withTimeout(PAGE_TIMEOUT_MS) { page() }
    } while (deleted >= pageSize)
}

/** Hands [ids] to [delete] at most [size] at a time, asking [allowed] before each part: the account may change. */
internal suspend fun deleteInBatches(
    ids: List<Long>,
    size: Int = BATCH_LIMIT,
    allowed: suspend () -> Boolean,
    delete: (List<Long>) -> Unit,
) {
    for (part in ids.chunked(size)) {
        if (!allowed()) return
        delete(part)
    }
}

/**
 * History and favorites in Firestore, one private branch per account: users/{uid}/analyses and
 * users/{uid}/favorites (the security rules only let the owner touch it).
 *
 * Firestore keeps a local cache and syncs by itself, so writes are not awaited: a write made
 * offline completes only when the server is reached, and the listeners already show it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FirestoreAnalysisStore(
    private val db: FirebaseFirestore,
    /** The signed-in account's uid, or null when nobody is signed in. */
    private val uid: Flow<String?>,
    private val now: () -> Long = System::currentTimeMillis,
) : AnalysisStore {

    /** The account whose data is being erased, until the deletion ends. */
    @Volatile var erasing: String? = null
        private set

    private val refused = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val saveFailures: Flow<Unit> = refused

    private fun refusal(message: String, error: Exception) {
        Log.w(TAG, message, error)
        refused.tryEmit(Unit)
    }

    private fun user(uid: String) = db.collection(USERS).document(uid)
    private fun analysesOf(uid: String) = user(uid).collection(ANALYSES)
    private fun favoritesOf(uid: String) = user(uid).collection(FAVORITES)

    override val analyses: Flow<List<AnalysisResult>> = uid.flatMapLatest { id ->
        if (id == null) {
            flowOf(emptyList())
        } else {
            listen(analysesOf(id), ::analysesIn)
        }
    }

    override val favorites: Flow<List<String>> = uid.flatMapLatest { id ->
        if (id == null) {
            flowOf(emptyList())
        } else {
            listen(favoritesOf(id).orderBy(FIELD_ADDED_AT), ::targetsIn)
        }
    }

    private fun analysesIn(snapshot: QuerySnapshot): List<AnalysisResult> = snapshot.documents.mapNotNull { doc ->
        doc.id.toLongOrNull()?.let { AnalysisMapper.fromMap(it, doc.data.orEmpty()) }
    }

    private fun targetsIn(snapshot: QuerySnapshot): List<String> =
        snapshot.documents.mapNotNull { it.getString(FIELD_TARGET) }

    override suspend fun owner(): String? = uid.first()

    /** Null, and nothing written, when [owner] is no longer the signed-in account (or nobody is). */
    override suspend fun save(result: AnalysisResult, owner: String?): Long? {
        if (owner == null || !canWrite(uid.first(), owner, erasing)) return null
        val id = newAnalysisId(result.date)
        analysesOf(owner).document(id.toString())
            .set(AnalysisMapper.toMap(result.copy(id = id)))
            .addOnFailureListener { refusal("Could not save the analysis", it) }
        return id
    }

    override suspend fun delete(id: Long) {
        val owner = uid.first() ?: return
        analysesOf(owner).document(id.toString()).delete()
            .addOnFailureListener { refusal("Could not delete the analysis", it) }
    }

    override suspend fun clear() {
        val owner = uid.first() ?: return
        deleteAll(analysesOf(owner), waitForServer = false)
    }

    /**
     * Decides only with lists the server confirmed. The offline cache can miss a favorite, or still count
     * what another phone deleted. Without an answer in time, the next analysis tries again.
     */
    override suspend fun trim(owner: String?, surplus: (List<AnalysisResult>, List<String>) -> List<Long>) {
        if (owner == null) return
        val (saved, favorites) = withTimeoutOrNull(PAGE_TIMEOUT_MS) {
            confirmed(analysesOf(owner)) to confirmed(favoritesOf(owner))
        } ?: return
        val old = withContext(Dispatchers.Default) { surplus(analysesIn(saved), targetsIn(favorites)) }
        deleteInBatches(old, allowed = { canWrite(uid.first(), owner, erasing) }) { ids ->
            val batch = db.batch()
            ids.forEach { batch.delete(analysesOf(owner).document(it.toString())) }
            // Nobody asked for this: a failure is not worth a message.
            batch.commit().addOnFailureListener { Log.w(TAG, "Could not trim the history", it) }
        }
    }

    override suspend fun setFavorite(target: String, favorite: Boolean) {
        val owner = uid.first() ?: return
        if (owner == erasing) return
        val doc = favoritesOf(owner).document(target)
        val task = if (favorite) {
            doc.set(mapOf(FIELD_TARGET to target, FIELD_ADDED_AT to now()))
        } else {
            doc.delete()
        }
        task.addOnFailureListener { refusal("Could not update the favorite", it) }
    }

    /**
     * Removes everything stored for [uid]; waits for the server so the account can then be deleted.
     * The documents are read from the server, so an outdated offline cache cannot hide any of them.
     */
    suspend fun deleteAllFor(uid: String) {
        erasing = uid
        deleteAll(analysesOf(uid), waitForServer = true)
        deleteAll(favoritesOf(uid), waitForServer = true)
        deleteAll(user(uid).collection(SETTINGS), waitForServer = true)
    }

    /** The deletion ended, well or not: if the account survived, it can write again. */
    fun endErasure() {
        erasing = null
    }

    /**
     * Asks the server for the favorites, which refreshes the offline cache: without it a background
     * check would see the list as it was when the app was last open.
     */
    suspend fun refreshFavorites() {
        val owner = uid.first() ?: return
        favoritesOf(owner).get(Source.SERVER).await()
    }

    private suspend fun deleteAll(collection: Query, waitForServer: Boolean) {
        if (waitForServer) {
            deleteInPages(BATCH_LIMIT) {
                val documents = collection.limit(BATCH_LIMIT.toLong()).get(Source.SERVER).await().documents
                if (documents.isNotEmpty()) {
                    val batch = db.batch()
                    documents.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
                documents.size
            }
        } else {
            collection.get(Source.DEFAULT).await().documents.chunked(BATCH_LIMIT).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().addOnFailureListener { refusal("Could not clear", it) }
            }
        }
    }

    /**
     * Live view of a query. A listener error (security rules, quota) ends the flow with
     * FarolException(DATA_UNAVAILABLE): the screens show it with "Try again" instead of an empty
     * list that would look like lost data.
     */
    private fun <T> listen(query: Query, transform: (QuerySnapshot) -> List<T>): Flow<List<T>> =
        snapshots(query)
            // Firestore answers on the main thread; reading the stored JSON happens elsewhere.
            .map(transform)
            .flowOn(Dispatchers.Default)

    /** What [query] gives once it is up to date with the server, this phone's own writes included. */
    private suspend fun confirmed(query: Query): QuerySnapshot =
        snapshots(query, MetadataChanges.INCLUDE).first { !it.metadata.isFromCache && !it.metadata.hasPendingWrites() }

    private fun snapshots(query: Query, changes: MetadataChanges = MetadataChanges.EXCLUDE): Flow<QuerySnapshot> =
        callbackFlow {
            val registration = query.addSnapshotListener(changes) { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Listener failed", error)
                    close(FarolException(ErrorType.DATA_UNAVAILABLE, error))
                } else if (snapshot != null) {
                    trySend(snapshot)
                }
            }
            awaitClose { registration.remove() }
        }
}
