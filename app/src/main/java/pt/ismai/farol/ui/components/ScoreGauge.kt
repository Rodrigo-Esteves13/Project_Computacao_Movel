package pt.ismai.farol.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.State
import pt.ismai.farol.domain.VerdictLevels
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.theme.FarolTheme

private const val COUNT_UP_MS = 800
private const val MAX_SCORE = 100f
private val RING_SIZE = 180.dp
private const val TICKS = 60
private const val SCAN_MS = 1400
private const val START_ANGLE = -90f

/** The user's own levels: every screen reads a score with the same ones, whenever it was saved. */
val LocalVerdictLevels = staticCompositionLocalOf { VerdictLevels.DEFAULT }

/** Critical 0-49, Warning 50-79, Good 80-100, unless the user set other levels. */
@Composable
@ReadOnlyComposable
fun stateForScore(score: Int): CheckState = LocalVerdictLevels.current.state(score)

/**
 * Large number + icon + label. score == null shows a dash; [analyzing] shows
 * "Analyzing" with a spinner (the score does not exist yet).
 *
 * The number counts up and a ring fills with it. When an analysis watched on screen finishes, a
 * short tone says how it went (nothing is played for saved results or with the phone on silent).
 * The system's "remove animations" setting switches the movement off.
 *
 * [below] goes under the label and is announced together with the score, only once.
 */
@Composable
fun ScoreGauge(
    score: Int?,
    modifier: Modifier = Modifier,
    analyzing: Boolean = false,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val state = score?.let { stateForScore(it) } ?: CheckState.UNAVAILABLE
    val shown by animateIntAsState(score ?: 0, tween(COUNT_UP_MS), label = "score")
    ResultTone(score, analyzing)
    // Announced when it changes, so the score is read as soon as the analysis finishes.
    Column(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Decoration only: the number and the label already say everything.
            Ring(
                fraction = shown / MAX_SCORE,
                color = if (analyzing && score == null) MaterialTheme.colorScheme.secondary else state.color(),
                track = MaterialTheme.colorScheme.surfaceVariant,
                scanning = analyzing && score == null,
                modifier = Modifier.size(RING_SIZE).clearAndSetSemantics {},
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
        below()
    }
}

@Composable
private fun ResultTone(score: Int?, analyzing: Boolean) {
    val feedback = rememberFeedback()
    val levels = LocalVerdictLevels.current
    var waiting by remember { mutableStateOf(analyzing) }
    LaunchedEffect(analyzing) {
        if (analyzing) {
            waiting = true
        } else if (waiting) {
            waiting = false
            if (score != null) {
                feedback.play(
                    when (levels.state(score)) {
                        CheckState.OK -> Cue.SUCCESS
                        CheckState.FAIL -> Cue.ERROR
                        else -> Cue.WARNING
                    },
                )
            }
        }
    }
}

/**
 * The gauge ring: tick marks, a glowing arc that fills with the score and, while the analysis is
 * still running, a light that sweeps around it.
 */
@Composable
private fun Ring(fraction: Float, color: Color, track: Color, scanning: Boolean, modifier: Modifier = Modifier) {
    // Only while scanning: an endless animation asks for frames even when nothing uses it.
    val angle = if (scanning) scanAngle() else null
    Canvas(modifier) {
        val stroke = 10.dp.toPx()
        val inset = 16.dp.toPx()
        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
        val topLeft = Offset(inset, inset)
        // Tick marks around the ring; the ones the score has reached take its colour.
        val reached = (fraction.coerceIn(0f, 1f) * TICKS).toInt()
        val radius = size.minDimension / 2
        repeat(TICKS) { i ->
            val long = i % 5 == 0
            val length = if (long) 7.dp.toPx() else 4.dp.toPx()
            rotate(i * 360f / TICKS, center) {
                drawLine(
                    color = if (i < reached) color.copy(alpha = 0.9f) else track,
                    start = Offset(center.x, center.y - radius + 1.dp.toPx()),
                    end = Offset(center.x, center.y - radius + 1.dp.toPx() + length),
                    strokeWidth = if (long) 2.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
        drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
        if (angle != null) {
            rotate(angle.value, center) {
                drawArc(
                    brush = Brush.sweepGradient(0f to Color.Transparent, 0.28f to color, 0.281f to Color.Transparent, center = center),
                    startAngle = 0f, sweepAngle = 100f, useCenter = false,
                    topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        } else {
            val sweep = 360f * fraction.coerceIn(0f, 1f)
            // The glow: the same arc, wider and faint, under the sharp one.
            drawArc(color.copy(alpha = 0.18f), START_ANGLE, sweep, false, topLeft, arcSize, style = Stroke(stroke * 2.2f, cap = StrokeCap.Round))
            drawArc(color, START_ANGLE, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun scanAngle(): State<Float> = rememberInfiniteTransition(label = "scan").animateFloat(
    0f, 360f, infiniteRepeatable(tween(SCAN_MS, easing = LinearEasing), RepeatMode.Restart), label = "angle",
)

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
