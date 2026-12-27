package pt.ismai.farol.data.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import pt.ismai.farol.domain.model.AnalysisResult

/**
 * Farol works without an account: then the analyses stay in [guest], in memory, and are gone when the
 * app closes. With an account everything goes to [account]. Favorites need an account.
 *
 * What a guest analyzed never moves to an account: the phone may have been in other hands.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class GuestStore(
    /** The signed-in account's uid, or null for a guest. */
    private val uid: Flow<String?>,
    private val guest: AnalysisStore,
    private val account: AnalysisStore,
) : AnalysisStore {
    private suspend fun current(): AnalysisStore = if (uid.first() == null) guest else account

    override val analyses: Flow<List<AnalysisResult>> =
        uid.flatMapLatest { if (it == null) guest.analyses else account.analyses }

    override val favorites: Flow<List<String>> = account.favorites

    override val saveFailures: Flow<Unit> = account.saveFailures

    override suspend fun owner(): String? = uid.first()

    /** An analysis started by a guest is dropped if somebody signed in before it ended. */
    override suspend fun save(result: AnalysisResult, owner: String?): Long? = when {
        owner != null -> account.save(result, owner)
        uid.first() == null -> guest.save(result, null)
        else -> null
    }

    override suspend fun delete(id: Long) = current().delete(id)

    override suspend fun clear() = current().clear()

    override suspend fun trim(owner: String?, surplus: (List<AnalysisResult>, List<String>) -> List<Long>) {
        if (owner != null) account.trim(owner, surplus) else if (uid.first() == null) guest.trim(null, surplus)
    }

    override suspend fun setFavorite(target: String, favorite: Boolean) = account.setFavorite(target, favorite)
}
