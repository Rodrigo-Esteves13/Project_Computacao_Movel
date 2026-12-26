package pt.ismai.farol.data.firestore

import pt.ismai.farol.data.repository.SyncedSettings
import pt.ismai.farol.data.repository.TIMEOUT_MAX_S
import pt.ismai.farol.data.repository.TIMEOUT_MIN_S
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.TrustedSites
import pt.ismai.farol.domain.model.ThemePref

/** Settings <-> Firestore map. Data from the server is never trusted: unknown values are dropped. */
object SettingsMapper {
    const val FIELD_THEME = "theme"
    const val FIELD_TIMEOUT = "timeoutSeconds"
    const val FIELD_SCORE = "score"
    const val FIELD_TRUSTED = "trusted"

    /** Only the fields that are set, so a partial save never erases the others. */
    fun toMap(settings: SyncedSettings): Map<String, Any> = buildMap {
        settings.theme?.let { put(FIELD_THEME, it.name) }
        settings.timeoutSeconds?.let { put(FIELD_TIMEOUT, it.coerceIn(TIMEOUT_MIN_S, TIMEOUT_MAX_S)) }
        settings.score?.let { put(FIELD_SCORE, it.encode()) }
        settings.trusted?.let { put(FIELD_TRUSTED, TrustedSites.encode(it)) }
    }

    fun fromMap(map: Map<String, Any?>): SyncedSettings = SyncedSettings(
        theme = (map[FIELD_THEME] as? String)?.let { name -> ThemePref.entries.firstOrNull { it.name == name } },
        timeoutSeconds = (map[FIELD_TIMEOUT] as? Number)?.toInt()?.coerceIn(TIMEOUT_MIN_S, TIMEOUT_MAX_S),
        score = ScoreSettings.decode(map[FIELD_SCORE] as? String),
        trusted = (map[FIELD_TRUSTED] as? String)?.let(TrustedSites::decode),
    )
}
