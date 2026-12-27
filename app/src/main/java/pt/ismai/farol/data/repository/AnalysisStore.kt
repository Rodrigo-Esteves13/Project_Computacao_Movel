package pt.ismai.farol.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import pt.ismai.farol.domain.model.AnalysisResult

/**
 * Where finished analyses and favorite targets are kept. The repository derives everything else
 * (history lines, favorite scores, cache) from these two collections.
 * [InMemoryAnalysisStore] is the stand-in used until the cloud store replaces it.
 */
interface AnalysisStore {
    /** Every saved analysis, in no particular order. */
    val analyses: Flow<List<AnalysisResult>>

    /** Favorite targets, in the order they were added. */
    val favorites: Flow<List<String>>

    /** The account the data belongs to right now (its uid), or null when there are no accounts or nobody is signed in. */
    suspend fun owner(): String?

    /**
     * Stores [result] for [owner] (read with [owner] when the work started) and returns the id it
     * was saved under, or null when nothing was written because the account changed meanwhile.
     */
    suspend fun save(result: AnalysisResult, owner: String?): Long?

    suspend fun delete(id: Long)
    suspend fun clear()

    /**
     * Deletes the analyses that [surplus] picks among everything [owner] has saved, given with their
     * favorites. Nothing is deleted if the account changed, or if the lists may be incomplete.
     */
    suspend fun trim(owner: String?, surplus: (analyses: List<AnalysisResult>, favorites: List<String>) -> List<Long>)

    suspend fun setFavorite(target: String, favorite: Boolean)

    /** One value each time the server refuses a write. */
    val saveFailures: Flow<Unit> get() = emptyFlow()
}

class InMemoryAnalysisStore : AnalysisStore {
    private val items = MutableStateFlow<List<AnalysisResult>>(emptyList())
    private val favoriteList = MutableStateFlow<List<String>>(emptyList())
    private var nextId = 1L

    override val analyses: Flow<List<AnalysisResult>> = items
    override val favorites: Flow<List<String>> = favoriteList

    /** No accounts here: there is no owner, and saving always works. */
    override suspend fun owner(): String? = null

    override suspend fun save(result: AnalysisResult, owner: String?): Long? {
        val id = synchronized(this) { nextId++ }
        items.update { it + result.copy(id = id) }
        return id
    }

    override suspend fun delete(id: Long) = items.update { list -> list.filterNot { it.id == id } }

    override suspend fun clear() {
        items.value = emptyList()
    }

    override suspend fun trim(owner: String?, surplus: (List<AnalysisResult>, List<String>) -> List<Long>) =
        items.update { list ->
            val old = surplus(list, favoriteList.value).toSet()
            list.filterNot { it.id in old }
        }

    override suspend fun setFavorite(target: String, favorite: Boolean) = favoriteList.update { list ->
        if (favorite) (list - target) + target else list - target
    }
}
