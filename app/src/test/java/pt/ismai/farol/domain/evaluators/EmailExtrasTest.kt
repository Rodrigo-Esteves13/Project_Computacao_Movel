package pt.ismai.farol.domain.evaluators

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ismai.farol.TestTexts

class EmailExtrasTest {
    private val emailExtras = EmailExtras(TestTexts)

    @Test fun bothPresent() {
        val note = emailExtras.note(mtaSts = true, tlsRpt = true)!!
        assertTrue(note.contains("MTA-STS: present"))
        assertTrue(note.contains("TLS-RPT: present"))
    }

    @Test fun missingOnesAreSaidSo() {
        val note = emailExtras.note(false, false)!!
        assertEquals("MTA-STS: not set.\nTLS-RPT: not set.", note)
    }

    @Test fun unknownOnesAreLeftOut() {
        assertEquals("TLS-RPT: not set.", emailExtras.note(null, false))
        assertNull(emailExtras.note(null, null))
    }
}
