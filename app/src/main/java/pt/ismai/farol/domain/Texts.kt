package pt.ismai.farol.domain

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * The texts the app builds outside the screens (check results, report, notification), taken from the
 * string resources. An interface, so the rules can be tested without an Android Context.
 */
interface Texts {
    fun get(@StringRes id: Int, vararg args: Any): String

    /** The singular or plural form for [count]. */
    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String
}
