package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.R

/** Decides what the background re-check of favorites tells the user. Pure, so it is easy to test. */
object FavoriteAlerts {
    private const val MAX_NAMES = 3

    /**
     * Favorites whose latest analysis was made at or after [sinceMs] and differs. What it differs
     * from is what [favorites] were built against (see AnalysisRepository.changesSince).
     */
    fun changedSince(favorites: List<FavoriteInfo>, sinceMs: Long): List<FavoriteInfo> =
        favorites.filter { it.changed && (it.date ?: 0L) >= sinceMs }

    /** One line for the notification. [changed] must not be empty. */
    fun message(changed: List<FavoriteInfo>, texts: Texts): String {
        val first = changed.first()
        if (changed.size == 1) return singleLine(first, texts)
        var names = changed.take(MAX_NAMES).joinToString(", ") { it.target }
        if (changed.size > MAX_NAMES) {
            names += " " + texts.get(R.string.notification_changed_more, changed.size - MAX_NAMES)
        }
        return texts.get(R.string.notification_changed_many, changed.size, names)
    }

    private fun what(f: FavoriteInfo): String =
        if (f.changedChecks.isEmpty()) "" else " (${f.changedChecks.joinToString(", ")})"

    private fun singleLine(f: FavoriteInfo, texts: Texts): String {
        val now = f.score
        val before = f.previousScore
        return when {
            now != null && before != null && now != before ->
                texts.get(R.string.notification_changed_scores, f.target, before, now) + what(f)
            f.changedChecks.isNotEmpty() ->
                texts.get(R.string.notification_changed_checks, f.target, f.changedChecks.joinToString(", "))
            else -> texts.get(R.string.notification_changed_one_check, f.target)
        }
    }
}
