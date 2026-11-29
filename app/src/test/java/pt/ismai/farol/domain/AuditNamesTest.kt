package pt.ismai.farol.domain

import java.net.IDN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One test for each audit finding about names. */
class AuditNamesTest {
    @Test fun m1_ordinaryNamesNearABrandAreNotFlagged() {
        assertNull(Lookalike.detect("revolt.chat"))
        assertNull(Lookalike.detect("apple-pie-recipes.com"))
        assertNull(Lookalike.detect("amazon-rainforest.org"))
        assertEquals("paypal", Lookalike.detect("paypal-login.com")?.brand)
        assertEquals("paypal", Lookalike.detect("secure-paypal.com")?.brand)
    }

    @Test fun m2_japaneseNamesAreNotMixedAlphabets() {
        // "Tokyo Tower" and "Japanese site"
        listOf("東京タワー.com", "日本のサイト.jp").forEach { name ->
            assertEquals(LookalikeKind.OTHER_ALPHABET, Lookalike.detect(IDN.toASCII(name))?.kind)
        }
    }

    @Test fun m3_brandInSubdomainsAndSwappedHyphenWordsAreCaught() {
        listOf("paypal.evil.com", "secure.paypal.verify-account.com", "paypa1-login.com").forEach { domain ->
            assertEquals(domain, "paypal", Lookalike.detect(domain)?.brand)
        }
        assertNull(Lookalike.detect("amazon.example.com"))
    }

    @Test fun sharedText_findsOnlyRealTargets() {
        assertEquals("a.com", SharedText.extractTarget("Ver:https://a.com"))
        assertEquals("a.com", SharedText.extractTarget("Isto custa...https://a.com"))
        assertEquals("b.com", SharedText.extractTarget("https://invalid and https://b.com"))
        assertNull(SharedText.extractTarget("https://invalid on github.com"))
        assertNull(SharedText.extractTarget("O preço é 1.2.3.4 hoje"))
        assertNull(SharedText.extractTarget("john@evil.com"))
    }
}
