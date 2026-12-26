package pt.ismai.farol.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.platform.UriHandler
import androidx.core.net.toUri

/** A browser of the phone, other than Farol. */
class Browser(val name: String, val packageName: String)

private fun webIntent(link: Uri) = Intent(Intent.ACTION_VIEW, link).addCategory(Intent.CATEGORY_BROWSABLE)

/** Any address does: only browsers accept them all. */
private val anySite = "https://example.com".toUri()

/** The apps that can open any link. Farol is one for Android, but it only asks: it is left out. */
fun Context.browsers(): List<Browser> =
    packageManager.queryIntentActivities(webIntent(anySite), PackageManager.MATCH_ALL)
        .filter { it.activityInfo.packageName != packageName }
        .distinctBy { it.activityInfo.packageName }
        .map { Browser(it.loadLabel(packageManager).toString(), it.activityInfo.packageName) }

/** The one the user chose comes first. */
fun List<Browser>.mainFirst(packageName: String?): List<Browser> = sortedByDescending { it.packageName == packageName }

/** Whether a link tapped in another app comes to Farol first. */
fun Context.opensLinksByDefault(): Boolean =
    packageManager.resolveActivity(webIntent(anySite), PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName == packageName

/** False if the browser refused the link or is gone. */
fun Context.openIn(browser: Browser, link: Uri): Boolean = runCatching {
    startActivity(webIntent(link).setPackage(browser.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

/** For the links of Farol's own screens: as the default for links, Farol would only ask about itself. */
class OutsideUriHandler(private val context: Context, private val mainBrowser: () -> String? = { null }) : UriHandler {
    override fun openUri(uri: String) {
        val link = uri.toUri()
        val other = if (context.opensLinksByDefault()) context.browsers().mainFirst(mainBrowser()).firstOrNull() else null
        if (other == null || !context.openIn(other, link)) context.startActivity(webIntent(link))
    }
}
