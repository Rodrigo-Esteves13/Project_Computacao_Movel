package pt.ismai.farol.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.theme.FarolTheme

private const val COUNT_UP_MS = 800
private const val MAX_SCORE = 100f
private val RING_SIZE = 180.dp
private const val TONE_VOLUME = 60
private const val TONE_MS = 500L

/** Critical 0-49, Warning 50-79, Good 80-100. */
fun stateForScore(score: Int): CheckState = when {
    score >= 80 -> CheckState.OK
    score >= 50 -> CheckState.WARNING
    else -> CheckState.FAIL
}

/**
 * Large number + icon + label. score == null shows a dash; [analyzing] shows
 * "Analyzing" with a spinner (the score does not exist yet).
 *
 * The number counts up and a ring fills with it. When an analysis watched on screen finishes, a
 * short tone says how it went (nothing is played for saved results or with the phone on silent).
 * The system's "remove animations" setting switches the movement off.
 */
@Composable
fun ScoreGauge(score: Int?, modifier: Modifier = Modifier, analyzing: Boolean = false) {
    val state = score?.let(::stateForScore) ?: CheckState.UNAVAILABLE
    val shown by animateIntAsState(score ?: 0, tween(COUNT_UP_MS), label = "score")
    ResultTone(score, analyzing)
    // Announced when it changes, so the score is read as soon as the analysis finishes.
    Column(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Decoration only: the number and the label already say everything.
            CircularProgressIndicator(
                progress = { shown / MAX_SCORE },
                modifier = Modifier.size(RING_SIZE).clearAndSetSemantics {},
                color = state.color(),
                strokeWidth = 10.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            val final = score?.toString() ?: "—"
            Text(
                if (score == null) "—" else shown.toString(),
                // Screen readers get the final value once, not every step of the count.
                modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(final) },
                color = state.color(),
                style = MaterialTheme.typography.displayLarge,
            )
        }
        if (analyzing && score == null) {
            AnalyzingLabel()
        } else {
            StateLabel(state)
        }
    }
}

@Composable
private fun ResultTone(score: Int?, analyzing: Boolean) {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf(analyzing) }
    LaunchedEffect(analyzing) {
        if (analyzing) {
            waiting = true
        } else if (waiting) {
            waiting = false
            if (score != null) playTone(context, stateForScore(score))
        }
    }
}

/** A device that cannot play the tone just stays quiet. */
private suspend fun playTone(context: Context, state: CheckState) {
    val audio = context.getSystemService(AudioManager::class.java) ?: return
    if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
    val tone = when (state) {
        CheckState.OK -> ToneGenerator.TONE_PROP_ACK
        CheckState.FAIL -> ToneGenerator.TONE_PROP_NACK
        else -> ToneGenerator.TONE_PROP_BEEP
    }
    val generator = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, TONE_VOLUME) }.getOrNull() ?: return
    try {
        generator.startTone(tone)
        delay(TONE_MS)
    } finally {
        generator.release()
    }
}

@Composable
private fun AnalyzingLabel() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            stringResource(R.string.score_analyzing),
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun StateLabel(state: CheckState) {
    val label = when (state) {
        CheckState.OK -> R.string.score_good
        CheckState.WARNING -> R.string.score_warning
        CheckState.FAIL -> R.string.score_critical
        CheckState.UNAVAILABLE -> R.string.state_unavailable
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StateIcon(state, withDescription = false)
        Text(
            stringResource(label),
            color = state.color(),
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ScoreGaugePreview() {
    FarolTheme {
        ScoreGauge(score = 72)
    }
}
