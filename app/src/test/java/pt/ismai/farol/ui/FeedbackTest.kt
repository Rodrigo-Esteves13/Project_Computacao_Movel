package pt.ismai.farol.ui

import android.content.Context
import android.media.AudioManager
import android.os.VibrationAttributes
import android.os.VibratorManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.ismai.farol.R
import pt.ismai.farol.ui.components.Cue
import pt.ismai.farol.ui.components.Feedback
import pt.ismai.farol.ui.components.notesFor
import pt.ismai.farol.ui.components.render
import pt.ismai.farol.ui.components.soundBlockedReason
import pt.ismai.farol.ui.components.touchVibrationOff
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeedbackTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator

    @Test fun theVibrationSwitchDecides() {
        Feedback(context, { false }, { false }).play(Cue.TAP)
        assertFalse(shadowOf(vibrator).isVibrating)
        Feedback(context, { false }, { true }).play(Cue.TAP)
        assertTrue(shadowOf(vibrator).isVibrating)
    }

    @Test fun anOutcomeVibratesLikeANotification_andATapLikeATouch() {
        val feedback = Feedback(context, { false }, { true })
        for (cue in Cue.entries) {
            feedback.play(cue)
            val expected = if (cue == Cue.TAP || cue == Cue.TICK) {
                VibrationAttributes.USAGE_TOUCH
            } else {
                VibrationAttributes.USAGE_NOTIFICATION
            }
            assertEquals("$cue", expected, (shadowOf(vibrator).vibrationAttributesFromLastVibration as VibrationAttributes).usage)
        }
    }

    @Test fun saysWhenThePhoneTurnsTouchVibrationOff() {
        Settings.System.putInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1)
        assertFalse(context.touchVibrationOff())
        Settings.System.putInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0)
        assertTrue(context.touchVibrationOff())
    }

    @Test fun everyCueButTheTickHasAnAudibleChimeThatEndsQuietly() {
        for (cue in Cue.entries - Cue.TICK) {
            val samples = render(notesFor(cue))
            assertTrue("$cue", samples.maxOf { abs(it.toInt()) } > Short.MAX_VALUE / 5)
            assertTrue("$cue", abs(samples.last().toInt()) < Short.MAX_VALUE / 50)
        }
        assertEquals(0, render(notesFor(Cue.TICK)).size)
    }

    @Test fun saysWhyTheSoundsAreQuiet() {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        assertNull(context.soundBlockedReason())
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        assertEquals(R.string.settings_sounds_no_volume, context.soundBlockedReason())
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertEquals(R.string.settings_sounds_silent, context.soundBlockedReason())
    }
}
