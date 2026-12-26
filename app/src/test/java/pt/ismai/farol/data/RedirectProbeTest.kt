package pt.ismai.farol.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ismai.farol.data.remote.Destination
import pt.ismai.farol.data.remote.RedirectProbe

/** Where the subdomains of a trusted site lead, with an interceptor that plays the sites: no network. */
class RedirectProbeTest {
    private val requested = mutableListOf<String>()

    private suspend fun destination(link: String, answer: (String) -> Pair<Int, String?>): Destination {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            requested += "${chain.request().method} $url"
            val (code, location) = answer(url)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("x").body("".toResponseBody())
                .apply { if (location != null) header("Location", location) }
                .build()
        }).build()
        return RedirectProbe(client).destination(link) { it == "a.com" || it.endsWith(".a.com") }
    }

    @Test fun aPageThatAnswers_isTrusted_andTheQueryIsNeverSent() = runBlocking<Unit> {
        assertEquals(Destination.Trusted, destination("https://x.a.com/p?token=secret#s") { 200 to null })
        assertEquals(listOf("HEAD https://x.a.com/p"), requested)
    }

    @Test fun aRedirectInsideTheTrustedSites_isFollowed() = runBlocking<Unit> {
        val end = destination("http://x.a.com/p") { if ("//x." in it) 302 to "http://login.a.com/in?next=1" else 200 to null }
        assertEquals(Destination.Trusted, end)
        assertEquals(listOf("HEAD https://x.a.com/p", "HEAD https://login.a.com/in"), requested)
    }

    @Test fun aRedirectToAnotherSite_isReportedAndNeverContacted() = runBlocking<Unit> {
        for (target in listOf("https://evil.example/x", "//evil.example", "http://a.com@evil.example/")) {
            requested.clear()
            assertEquals(target, Destination.Elsewhere("evil.example"), destination("https://x.a.com/go") { 301 to target })
            assertEquals(listOf("HEAD https://x.a.com/go"), requested)
        }
    }

    @Test fun whenNothingCanBeTold_itSaysSo() = runBlocking<Unit> {
        assertEquals(Destination.Unknown, destination("https://x.a.com/") { throw IOException("down") })
        assertEquals(Destination.Unknown, destination("https://x.a.com/") { 405 to null })
        assertEquals(Destination.Unknown, destination("https://x.a.com/") { 302 to null })
        assertEquals(Destination.Unknown, destination("https://x.a.com/") { 302 to "/again" })
    }
}
