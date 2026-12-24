package pt.ismai.farol.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedTextTest {
    @Test fun plainLink_givesTheHost() {
        assertEquals("example.com", SharedText.extractTarget("https://example.com/path?x=1"))
    }

    @Test fun linkInsideASentence_isFound() {
        assertEquals("example.com", SharedText.extractTarget("Look at this https://Example.com/a, it is great!"))
    }

    @Test fun linkWinsOverAnEarlierBareDomain() {
        assertEquals("real.org", SharedText.extractTarget("not.this see https://real.org now"))
    }

    @Test fun bareDomainAndIp_areAccepted() {
        assertEquals("github.com", SharedText.extractTarget("github.com"))
        assertEquals("8.8.8.8", SharedText.extractTarget("8.8.8.8"))
    }

    @Test fun bareIpInsideASentence_isNotATarget() {
        assertNull(SharedText.extractTarget("check 8.8.8.8 please"))
        assertEquals("8.8.8.8", SharedText.extractTarget("check http://8.8.8.8 please"))
    }

    @Test fun parenthesesAndTrailingDotAreIgnored() {
        assertEquals("example.com", SharedText.extractTarget("(see https://example.com)."))
    }

    @Test fun textWithoutAHost_givesNull() {
        assertNull(SharedText.extractTarget("hello there, how are you?"))
        assertNull(SharedText.extractTarget("   "))
        assertNull(SharedText.extractTarget(null))
    }

    @Test fun unsafeSchemes_areNotAccepted() {
        assertNull(SharedText.extractTarget("javascript:alert(1)"))
    }

    @Test fun aMessageWithSeveralLinks_givesEachHostOnce() {
        assertEquals(
            listOf("a.com", "b.org"),
            SharedText.extractTargets("Pay at https://a.com/x or https://b.org, then https://A.com/y"),
        )
        assertEquals(listOf("a.com", "b.org"), SharedText.extractTargets("a.com or b.org"))
        assertEquals(emptyList<String>(), SharedText.extractTargets("see you at 5"))
        // The second address must not hide behind the first because it has no "https://".
        assertEquals(listOf("dhl.com", "parcel.example"), SharedText.extractTargets("https://dhl.com/pt pay at parcel.example"))
    }

    @Test fun wordsThatOnlyLookLikeDomainsAreLeftOut() {
        assertNull(SharedText.extractTarget("obrigado.Clique aqui"))
        assertNull(SharedText.extractTarget("Veja a fatura.pdf em anexo"))
        assertEquals(listOf("ctt-pt.com"), SharedText.extractTargets("retida.Pague aqui https://ctt-pt.com/a"))
    }

    @Test fun punctuationAroundAnAddressIsDropped() {
        assertEquals("ctt-pt.com", SharedText.extractTarget("Pague em:ctt-pt.com/x"))
        assertEquals("ctt.pt", SharedText.extractTarget("ver \u201cctt.pt\u201d hoje"))
        assertEquals("evil.com", SharedText.extractTarget("https://evil.com\u201d"))
        assertEquals("ctt.pt", SharedText.extractTarget("https://ctt.pt.Obrigado"))
    }

    @Test fun linksLeftOutAreCounted() {
        assertEquals(1, SharedText.ignoredLinks("https://real.pt e http://3232235777x/x"))
        assertEquals(0, SharedText.ignoredLinks("https://real.pt"))
    }

    @Test
    fun theLinkOfTheChosenTargetIsKeptWhole() {
        val text = "Pay at https://one.example/a?b=1#c, or see two.example and https://three.example/x"
        assertEquals("https://one.example/a?b=1#c", SharedText.linkTo(text, "one.example"))
        assertEquals("https://three.example/x", SharedText.linkTo(text, "three.example"))
        assertNull("written without a link", SharedText.linkTo(text, "two.example"))
        assertNull(SharedText.linkTo(null, "one.example"))
    }

    @Test
    fun twoLinksToTheSameSite_offerNone() {
        assertNull(SharedText.linkTo("https://a.example/1 https://a.example/2", "a.example"))
        assertEquals("https://a.example/1", SharedText.linkTo("https://a.example/1 https://a.example/1", "a.example"))
    }

    @Test
    fun theLinkBelongsToTheSiteItReallyOpens() {
        val trap = "https://paypal.com@evil.example/login"
        assertEquals(trap, SharedText.linkTo(trap, "evil.example"))
        assertNull(SharedText.linkTo(trap, "paypal.com"))
    }
}
