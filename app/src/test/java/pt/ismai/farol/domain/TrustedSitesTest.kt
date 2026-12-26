package pt.ismai.farol.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustedSitesTest {
    private val alone = TrustedSite("github.com")
    private val family = TrustedSite("github.com", withSubdomains = true)

    private fun check(link: String, vararg sites: TrustedSite) =
        TrustedSites.check(link, TargetNormalizer.parse(link)?.value, sites.toList())

    private fun trusted(link: String, vararg sites: TrustedSite) = check(link, *sites) is LinkTrust.Trusted

    @Test fun aSiteAlone_coversItselfAndItsWww() {
        assertTrue(trusted("https://github.com/a?b=c#d", alone))
        assertTrue(trusted("https://www.github.com/", alone))
        assertTrue(trusted("HTTPS://GitHub.com./", alone))
        assertFalse(trusted("https://gist.github.com/", alone))
    }

    @Test fun withSubdomains_coversThemButNotSimilarNames() {
        assertTrue(trusted("https://gist.github.com/", family))
        assertTrue(trusted("https://a.b.github.com/", family))
        listOf("https://notgithub.com/", "https://github.com.evil.example/", "https://github.co/").forEach {
            assertEquals(it, LinkTrust.None, check(it, family))
        }
    }

    @Test fun theSiteItselfWinsOverTheOneThatCoversIt() {
        val gist = TrustedSite("gist.github.com", evenIfCritical = true)
        assertEquals(gist, TrustedSites.find("gist.github.com", listOf(family, gist)))
    }

    @Test fun aNameBeforeTheAt_isNeverTrusted() {
        assertFalse(trusted("https://github.com@evil.example/", family))
        assertFalse(trusted("https://user@github.com/", family))
        assertFalse(trusted("https://evil.example\\@github.com/", family))
    }

    @Test fun pagesOfOtherPeople_areNotCoveredByTheProvider() {
        val google = TrustedSite("google.com", withSubdomains = true)
        assertTrue(trusted("https://mail.google.com/", google))
        assertFalse(trusted("https://sites.google.com/view/x", google))
        assertFalse(trusted("https://someone.github.io/", TrustedSite("github.io", withSubdomains = true)))
        assertTrue(trusted("https://someone.github.io/", TrustedSite("someone.github.io")))
    }

    @Test fun aLinkThatCarriesAnotherSite_isNotTrusted() {
        val google = TrustedSite("google.com")
        val evil = LinkTrust.LeadsElsewhere("evil.example")
        listOf(
            "https://google.com/url?q=https://evil.example/a",
            "https://google.com/url?q=https%3A%2F%2Fevil.example%2Fa",
            "https://google.com/url?q=https%253A%252F%252Fevil.example",
            "https://google.com/url?q=//evil.example",
            "https://google.com/go/HTTP://evil.example",
            "https://google.com/#https:%5C%5Cevil.example",
            "https://google.com/url?q=https://google.com%2523@evil.example",
        ).forEach { assertEquals(it, evil, check(it, google)) }
    }

    @Test fun aLinkThatCarriesATrustedSite_isTrusted() {
        assertTrue(trusted("https://github.com/login?return_to=https%3A%2F%2Fgithub.com%2Fa", alone))
        assertTrue(trusted("https://github.com/x?u=https://umaia.pt/", alone, TrustedSite("umaia.pt")))
        assertTrue(trusted("https://github.com/a//b?x=1&y=100%", alone))
    }

    @Test fun tooManyLayersOfEncoding_areNotTrusted() {
        assertEquals(LinkTrust.LeadsElsewhere(null), check("https://github.com/?q=%25252525252541", alone))
    }

    @Test fun someAddressesCannotBeTrusted() {
        assertFalse(TrustedSites.canTrust("bit.ly"))
        assertFalse(TrustedSites.canTrust("sites.google.com"))
        assertTrue(TrustedSites.canTrust("github.com"))
        assertTrue(TrustedSites.canIncludeSubdomains("umaia.pt"))
        listOf("com.pt", "co.uk", "192.168.1.1", "github.io", "someone.github.io", "amazonaws.com").forEach {
            assertFalse(it, TrustedSites.canIncludeSubdomains(it))
        }
    }

    @Test fun theListSurvivesBeingSaved() {
        val sites = listOf(family, TrustedSite("a.pt", evenIfCritical = true), TrustedSite("b.pt", true, true), TrustedSite("8.8.8.8"))
        assertEquals("github.com subdomains,a.pt critical,b.pt subdomains critical,8.8.8.8", TrustedSites.encode(sites))
        assertEquals(sites, TrustedSites.decode(TrustedSites.encode(sites)))
        assertEquals(emptyList<TrustedSite>(), TrustedSites.decode(TrustedSites.encode(emptyList())))
    }

    @Test fun whatTheScreensRefuse_isDroppedFromASavedList() {
        assertEquals(
            listOf(alone, TrustedSite("github.io")),
            TrustedSites.decode("github.com,github.com critical,bit.ly,sites.google.com,github.io subdomains,www.a.pt,A.pt,a b,,https://a.pt"),
        )
    }
}
