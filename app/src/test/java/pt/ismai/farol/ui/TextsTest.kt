package pt.ismai.farol.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.R
import pt.ismai.farol.TestTexts
import pt.ismai.farol.util.AndroidTexts

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TextsTest {
    private val texts by lazy { AndroidTexts(ApplicationProvider.getApplicationContext<Application>()) }

    /** The plain JVM reader used by the other tests must give what Android gives. */
    @Test
    fun testTextsReadTheResourcesAsAndroidDoes() {
        // R also lists the strings of the libraries, which TestTexts does not have: only ours are compared.
        val own = R.string::class.java.fields.filter { runCatching { TestTexts.get(it.getInt(null)) }.isSuccess }
        assertTrue(own.size > 150)
        own.forEach { assertEquals(it.name, texts.get(it.getInt(null)), TestTexts.get(it.getInt(null))) }

        val ownPlurals = R.plurals::class.java.fields
            .filter { runCatching { TestTexts.plural(it.getInt(null), 1, 1) }.isSuccess }
        assertEquals(7, ownPlurals.size)
        for (field in ownPlurals) {
            val id = field.getInt(null)
            for (n in 0..3) assertEquals(field.name, texts.plural(id, n, n), TestTexts.plural(id, n, n))
        }
    }

    /** French uses the singular for 0: the English texts must not. */
    @Config(qualifiers = "fr-rFR")
    @Test
    fun pluralsFollowEnglishRulesOnAnyDevice() {
        assertEquals("0 days", texts.plural(R.plurals.duration_days, 0, 0))
        assertEquals("1 day", texts.plural(R.plurals.duration_days, 1, 1))
    }
}
