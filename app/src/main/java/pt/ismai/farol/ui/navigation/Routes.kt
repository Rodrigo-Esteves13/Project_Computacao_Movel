package pt.ismai.farol.ui.navigation

import android.net.Uri

/** App routes. Only strings and ids are passed. */
object Routes {
    const val AUTH = "auth"
    const val HOME = "home"
    const val NETWORK = "network"
    const val FAVORITES = "favorites"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val SCORE_SETTINGS = "score_settings"
    const val VIRUSTOTAL = "virustotal"
    const val TRUSTED = "trusted"

    const val ARG_TARGET = "target"
    const val ARG_ANALYSIS_ID = "analysisId"
    const val ARG_CHECK = "check"
    const val ARG_LINK = "link"
    const val NO_ANALYSIS = -1L

    const val RESULT = "result/{$ARG_TARGET}?$ARG_ANALYSIS_ID={$ARG_ANALYSIS_ID}&$ARG_LINK={$ARG_LINK}"
    const val DETAIL = "detail/{$ARG_ANALYSIS_ID}/{$ARG_CHECK}"

    /** [link]: where [target] came from, offered again under the result. */
    fun result(target: String, analysisId: Long = NO_ANALYSIS, link: String? = null) =
        "result/${Uri.encode(target)}?$ARG_ANALYSIS_ID=$analysisId" +
            link?.let { "&$ARG_LINK=${Uri.encode(it)}" }.orEmpty()

    fun detail(analysisId: Long, check: String) = "detail/$analysisId/${Uri.encode(check)}"
}
