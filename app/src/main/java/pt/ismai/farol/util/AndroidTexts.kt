package pt.ismai.farol.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import java.util.Locale
import pt.ismai.farol.R
import pt.ismai.farol.domain.Texts

/** [Texts] read from the Android resources. */
class AndroidTexts(context: Context) : Texts {
    private val ctx = context.applicationContext

    /** Without arguments the text is returned as it is, not read as a format. */
    override fun get(id: Int, vararg args: Any): String =
        if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)

    /**
     * Android picks the plural form with the rules of the device language, which may be one Farol has
     * no texts in. The rules of the language of the texts are used: otherwise a French phone, which
     * gets the English texts, would show "0 day".
     */
    // Lint warns that an app bundle may not ship other languages; Farol is an APK, with all of them.
    @SuppressLint("AppBundleLocaleChanges")
    override fun plural(id: Int, count: Int, vararg args: Any): String {
        val configuration = Configuration(ctx.resources.configuration).apply { setLocale(Locale.forLanguageTag(ctx.getString(R.string.text_language))) }
        return ctx.createConfigurationContext(configuration).resources.getQuantityString(id, count, *args)
    }
}
