package pt.ismai.farol.util

import java.net.IDN
import java.net.URLDecoder

/** Where a web link leads, read as browsers do, also for hosts Farol cannot analyze. */
class LinkHost(
    /** Null when it cannot be told. Non-ASCII names come in their "xn--" form. */
    val host: String?,
    /** There is text before an "@": it is not the site. */
    val hasUserInfo: Boolean,
)

private const val AUTHORITY_END = "/\\?#"
private const val NEVER_IN_A_HOST = "<>\"'@/\\?#%^|`{}"

fun linkHost(link: String): LinkHost {
    // Browsers drop tabs and line breaks, and read "\" as "/".
    val clean = link.filterNot { it == '\t' || it == '\n' || it == '\r' }.trim()
    val authority = clean.substringAfter(':', "").trimStart('/', '\\').takeWhile { it !in AUTHORITY_END }
    val hostAndPort = authority.substringAfterLast('@')
    val raw = if (hostAndPort.startsWith("[")) {
        if (']' in hostAndPort) hostAndPort.substringBefore(']') + "]" else ""
    } else {
        hostAndPort.substringBefore(':')
    }
    val host = runCatching {
        val decoded = URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        if (decoded.all { it.code < 128 }) decoded.lowercase() else IDN.toASCII(decoded, IDN.ALLOW_UNASSIGNED).lowercase()
    }.getOrNull()?.takeIf { name ->
        name.isNotEmpty() && name.none { it.isWhitespace() || it.isISOControl() || it in NEVER_IN_A_HOST }
    }
    return LinkHost(host, hasUserInfo = '@' in authority)
}
