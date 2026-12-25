package pt.ismai.farol.domain

import java.net.IDN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookalikeTest {
    private fun brandOf(domain: String) = Lookalike.detect(domain)?.takeIf { it.kind == LookalikeKind.SIMILAR_TO_BRAND }?.brand

    @Test fun letterSwapsAndDigitsAreCaught() {
        assertEquals("paypal", brandOf("paypa1.com"))
        assertEquals("google", brandOf("g00gle.com"))
        assertEquals("microsoft", brandOf("rnicrosoft.com"))
        assertEquals("amazon", brandOf("arnazon.com"))
    }

    @Test fun oneLetterTypoIsCaught() {
        assertEquals("facebook", brandOf("facebok.com"))
        assertEquals("netflix", brandOf("netfliix.net"))
    }

    @Test fun brandInsideAHyphenatedNameIsCaught() {
        assertEquals("paypal", brandOf("paypal-login.com"))
        assertEquals("santander", brandOf("secure-santander.pt"))
    }

    @Test fun realBrandNamesAreNotFlagged() {
        assertNull(Lookalike.detect("google.com"))
        assertNull(Lookalike.detect("paypal.me"))
        assertNull(Lookalike.detect("www.google.pt"))
    }

    @Test fun unrelatedDomainsAreNotFlagged() {
        assertNull(Lookalike.detect("example.com"))
        assertNull(Lookalike.detect("ismai.pt"))
        assertNull(Lookalike.detect("github.io"))
    }

    @Test fun shortNamesAreNotTypoMatched() {
        assertNull(Lookalike.detect("appl.com"))
    }

    @Test fun typoBeforeATwoPartEndingIsCaught() {
        assertEquals("paypal", brandOf("paypa1.com.pt"))
        assertEquals("google", brandOf("www.g00gle.co.uk"))
        assertNull(Lookalike.detect("www.google.com.br"))
    }

    @Test fun brandAddressUsedAsASubdomainIsCaught() {
        assertEquals("paypal", brandOf("paypal.com.evil.net"))
        assertEquals("caixa", brandOf("www.caixa.pt.example.org"))
        assertEquals("paypal", brandOf("paypa1.com.evil.net"))
    }

    @Test fun brandAloneAsASubdomainIsNotFlagged() {
        assertNull(Lookalike.detect("amazon.example.com"))
    }

    @Test fun distinctiveBrandAsASubdomainIsCaught() {
        assertEquals("github", brandOf("docs.github.example.org"))
        assertEquals("paypal", brandOf("paypal.evil.com"))
        assertEquals("apple", brandOf("apple-support.evil.com"))
    }

    @Test fun ordinaryWordsNearAShortBrandAreNotFlagged() {
        assertNull(Lookalike.detect("baixa.pt"))
        assertNull(Lookalike.detect("apply.com"))
    }

    @Test fun mixedAlphabetsAreCaught() {
        // "a" in Cyrillic inside a Latin word
        val domain = IDN.toASCII("pаypal.com")
        assertEquals(LookalikeKind.MIXED_ALPHABETS, Lookalike.detect(domain)?.kind)
    }

    @Test fun wholeNameInAnotherAlphabetIsReported() {
        val domain = IDN.toASCII("арре.com")
        assertEquals(LookalikeKind.OTHER_ALPHABET, Lookalike.detect(domain)?.kind)
    }

    @Test fun accentedLatinNamesAreOrdinary() {
        assertNull(Lookalike.detect(IDN.toASCII("café.pt")))
    }

    @Test fun editDistanceHelper() {
        assertTrue(Lookalike.oneEditApart("paypal", "paypa"))
        assertTrue(Lookalike.oneEditApart("paypal", "paypall"))
        assertTrue(Lookalike.oneEditApart("paypal", "paypol"))
        assertFalse(Lookalike.oneEditApart("paypal", "paypal"))
        assertFalse(Lookalike.oneEditApart("paypal", "pyapal"))
    }

    @Test fun pagesOnFreeHostsAreJudgedByTheirOwnName() {
        assertEquals("paypal", brandOf("paypal-login.github.io"))
        assertEquals("santander", brandOf("santander-login.github.io"))
        assertNull(Lookalike.detect("google.github.io"))
    }

    @Test fun portugueseBaitAndAccentsAreSeen() {
        assertEquals("mbway", brandOf("mbway-confirmar.com"))
        assertEquals("santander", brandOf("santander-pagamento.com"))
        assertEquals("paypal", brandOf(IDN.toASCII("p\u00e1ypal.com")))
        assertEquals("netflix", brandOf(IDN.toASCII("netfl\u0131x.com")))
    }

    @Test fun realNamesNextToABrandAreNotAccused() {
        listOf("paypay.pt", "www.finance.gov.au", "finance.pt", "amazone.de").forEach { assertNull(it, Lookalike.detect(it)) }
    }

    @Test fun portugueseNamesNextToABaitWordAreCaught() {
        assertEquals("ctt", brandOf("ctt-entrega.com"))
        assertEquals("ctt", brandOf("cttencomenda.com"))
        assertEquals("ctt", brandOf("taxa-ctt.info"))
        assertEquals("financas", brandOf("financas-reembolso.com"))
        assertEquals("edp", brandOf("fatura-edp.net"))
        assertEquals("multibanco", brandOf("multibanc0.com"))
        assertEquals("ctt", brandOf("ctt.pt.evil.net"))
        assertEquals("dhl", brandOf("dhl.top"))
    }

    @Test fun realSitesNearThePortugueseNamesAreNotAccused() {
        listOf(
            "ctt.pt", "www.ctt.pt", "cttexpresso.com", "www.portaldasfinancas.gov.pt", "faturas.nos.pt", "edp.pt",
            "clientes.edp.pt", "dhl.shop.example.com", "nos.example.com", "continent.com", "morten.dk", "worden.com",
            "applepay.com", "googlesupport.com", "financas.example.com", "nostalgia.pt", "bpi.pt", "meo.pt", "olx.pt",
        ).forEach { assertNull(it, Lookalike.detect(it)) }
    }

    @Test fun aBrandUnderAnEndingItDoesNotUseIsSuspicious() {
        assertEquals("paypal", brandOf("paypal.top"))
        assertEquals("mbway", brandOf("www.mbway.xyz"))
        listOf("paypal.com", "paypal.de", "google.dev", "apple.top", "caixa.xyz", "example.top")
            .forEach { assertNull(it, Lookalike.detect(it)) }
    }
}
