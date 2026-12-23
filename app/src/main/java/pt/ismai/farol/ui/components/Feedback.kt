package pt.ismai.farol.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pt.ismai.farol.R
import pt.ismai.farol.data.repository.farolDataStore

private val SOUNDS_KEY = booleanPreferencesKey("ui_sounds")
private val VIBRATION_KEY = booleanPreferencesKey("ui_vibration")

/** Not tied to a screen: the tap on "Analyze" leaves the screen at once and must still be heard. */
private val playback = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** The interface sounds switch of the settings; on by default. */
fun Context.uiSoundsFlow(): Flow<Boolean> =
    farolDataStore.data.catch { }.map { it[SOUNDS_KEY] ?: true }

suspend fun Context.setUiSounds(enabled: Boolean) {
    farolDataStore.edit { it[SOUNDS_KEY] = enabled }
}

/** The vibration switch of the settings; on by default. */
fun Context.uiVibrationFlow(): Flow<Boolean> =
    farolDataStore.data.catch { }.map { it[VIBRATION_KEY] ?: true }

suspend fun Context.setUiVibration(enabled: Boolean) {
    farolDataStore.edit { it[VIBRATION_KEY] = enabled }
}

/** Why the phone itself keeps the sounds quiet, or null if they can be heard. */
@StringRes
internal fun Context.soundBlockedReason(): Int? {
    val audio = getSystemService(AudioManager::class.java) ?: return null
    return when {
        audio.ringerMode != AudioManager.RINGER_MODE_NORMAL -> R.string.settings_sounds_silent
        audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 -> R.string.settings_sounds_no_volume
        else -> null
    }
}

/** Whether the phone's touch vibration is off, which also silences the taps and sliders of Farol. */
@Suppress("DEPRECATION") // Still written by the system, and the only public way to read it.
internal fun Context.touchVibrationOff(): Boolean =
    Settings.System.getInt(contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0

/** A short sound and a tap of the vibration motor for an interaction. */
enum class Cue {
    TAP, TICK, SUCCESS, WARNING, ERROR;

    /** Answers a finger on the screen; the others report an outcome. */
    internal val isTouch get() = this == TAP || this == TICK
}

/**
 * Small sounds and vibrations that answer the user's touch, each with its own switch in the
 * settings. The sound uses the media volume and is off in silent or vibrate mode. Taps
 * and ticks follow the phone's touch vibration, which many people turn off. An outcome (a finished
 * analysis, saved settings) is news, not a touch, so it follows the vibration of notifications.
 */
@Immutable
class Feedback internal constructor(
    private val context: Context,
    private val soundsOn: () -> Boolean,
    private val vibrationOn: () -> Boolean,
) {
    fun play(cue: Cue) {
        // A phone that cannot vibrate or play just stays quiet.
        if (vibrationOn()) runCatching { vibrate(cue) }
        if (cue == Cue.TICK || !soundsOn() || context.soundBlockedReason() != null) return
        playback.launch { runCatching { playChime(notesFor(cue)) } }
    }

    private fun vibrate(cue: Cue) {
        val vibrator = vibrator() ?: return
        if (!vibrator.hasVibrator()) return
        val effect = effectFor(cue)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val usage = if (cue.isTouch) VibrationAttributes.USAGE_TOUCH else VibrationAttributes.USAGE_NOTIFICATION
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(usage))
        } else {
            val usage =
                if (cue.isTouch) AudioAttributes.USAGE_ASSISTANCE_SONIFICATION else AudioAttributes.USAGE_NOTIFICATION
            val attributes = AudioAttributes.Builder().setUsage(usage).build()
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, attributes)
        }
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }

    /** Pairs of pause and pulse, in milliseconds. Shorter pulses are not felt on simple motors. */
    private fun effectFor(cue: Cue): VibrationEffect = when (cue) {
        Cue.TICK -> VibrationEffect.createOneShot(15, VibrationEffect.DEFAULT_AMPLITUDE)
        Cue.TAP -> VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE)
        Cue.SUCCESS -> VibrationEffect.createWaveform(longArrayOf(0, 35, 70, 60), -1)
        Cue.WARNING -> VibrationEffect.createWaveform(longArrayOf(0, 70, 90, 70), -1)
        Cue.ERROR -> VibrationEffect.createWaveform(longArrayOf(0, 90, 70, 90, 70, 160), -1)
    }
}

@Composable
fun rememberFeedback(): Feedback {
    val context = LocalContext.current
    val sounds by remember(context) { context.uiSoundsFlow() }.collectAsState(initial = true)
    val vibration by remember(context) { context.uiVibrationFlow() }.collectAsState(initial = true)
    val soundsNow = rememberUpdatedState(sounds)
    val vibrationNow = rememberUpdatedState(vibration)
    return remember(context) { Feedback(context, { soundsNow.value }, { vibrationNow.value }) }
}
