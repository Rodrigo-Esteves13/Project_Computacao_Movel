package pt.ismai.farol.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.collectAsState
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pt.ismai.farol.data.repository.farolDataStore

private const val TONE_VOLUME = 55
private const val TONE_MS = 220L

private val SOUNDS_KEY = booleanPreferencesKey("ui_sounds")

/** The interface sounds switch of the settings; on by default. */
fun Context.uiSoundsFlow(): Flow<Boolean> =
    farolDataStore.data.catch { }.map { it[SOUNDS_KEY] ?: true }

suspend fun Context.setUiSounds(enabled: Boolean) {
    farolDataStore.edit { it[SOUNDS_KEY] = enabled }
}

/** A short sound and a tap of the vibration motor for an interaction. */
enum class Cue { TAP, TICK, SUCCESS, WARNING, ERROR }

/**
 * Small sounds and haptics that answer the user's touch. The sound is off in silent or vibrate
 * mode and when the user turned it off in the settings; the haptic tap is the system's own, so
 * it follows the system's touch feedback setting.
 */
@Immutable
class Feedback internal constructor(
    private val context: Context,
    private val haptic: HapticFeedback,
    private val scope: CoroutineScope,
    private val soundsOn: () -> Boolean,
) {
    fun play(cue: Cue) {
        haptic.performHapticFeedback(
            when (cue) {
                Cue.TICK -> HapticFeedbackType.SegmentFrequentTick
                Cue.TAP -> HapticFeedbackType.ContextClick
                Cue.SUCCESS -> HapticFeedbackType.Confirm
                Cue.WARNING, Cue.ERROR -> HapticFeedbackType.Reject
            },
        )
        if (cue == Cue.TICK || !soundsOn()) return
        val tone = when (cue) {
            Cue.TAP -> ToneGenerator.TONE_PROP_PROMPT
            Cue.SUCCESS -> ToneGenerator.TONE_PROP_ACK
            Cue.WARNING -> ToneGenerator.TONE_PROP_BEEP
            else -> ToneGenerator.TONE_PROP_NACK
        }
        scope.launch { beep(context, tone) }
    }

    /** A device that cannot play the tone just stays quiet. */
    private suspend fun beep(context: Context, tone: Int) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val generator = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, TONE_VOLUME) }
            .getOrNull() ?: return
        try {
            generator.startTone(tone)
            delay(TONE_MS)
        } finally {
            generator.release()
        }
    }
}

@Composable
fun rememberFeedback(): Feedback {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sounds = rememberUpdatedState(context.uiSoundsFlow().collectAsState(initial = true).value)
    return remember(context, haptic, scope) { Feedback(context, haptic, scope) { sounds.value } }
}
