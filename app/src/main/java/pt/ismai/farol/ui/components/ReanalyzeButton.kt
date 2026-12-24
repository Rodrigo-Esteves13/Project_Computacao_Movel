package pt.ismai.farol.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.ui.theme.FarolTheme

private const val SPIN_MS = 1100
private const val FULL_TURN = 360f

/**
 * Asks for fresh data. It looks like the cards above it: same surface, same light edge. The arrow
 * turns while the analysis runs.
 */
@Composable
fun ReanalyzeButton(analyzing: Boolean, offline: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val feedback = rememberFeedback()
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = { feedback.play(Cue.TAP); onClick() },
        enabled = !analyzing && !offline,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (offline) Modifier else Modifier.neonEdge()),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.surfaceContainerHighest,
            contentColor = colors.onSurface,
            disabledContainerColor = colors.surfaceContainerHighest.copy(alpha = if (offline) 0.4f else 1f),
            // While analyzing it is busy, not unavailable: the text stays readable.
            disabledContentColor = colors.onSurface.copy(alpha = if (offline) 0.38f else 1f),
        ),
    ) {
        RefreshIcon(spinning = analyzing, dimmed = offline)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(if (analyzing) R.string.score_analyzing else R.string.result_reanalyze),
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

/** Decoration: the label next to it says the same. */
@Composable
private fun RefreshIcon(spinning: Boolean, dimmed: Boolean) {
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = if (dimmed) 0.38f else 1f)
    val turn = if (spinning) {
        val angle by rememberInfiniteTransition(label = "refresh")
            .animateFloat(0f, FULL_TURN, infiniteRepeatable(tween(SPIN_MS, easing = LinearEasing)), label = "angle")
        Modifier.graphicsLayer { rotationZ = angle }
    } else {
        Modifier
    }
    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(20.dp).then(turn), tint = tint)
}

@Preview
@Composable
private fun ReanalyzeButtonPreview() {
    FarolTheme { ReanalyzeButton(analyzing = false, offline = false, onClick = {}) }
}
