package pt.ismai.farol.ui.components

import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.ui.theme.FarolTheme

private const val ENTER_MS = 300
private val ENTER_OFFSET = 24.dp

/** A single Composable draws any check. */
@Composable
fun CheckCard(v: Check, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    // One TalkBack stop per card: state, title and summary are read together.
    // Each card fades and slides in once; scrolling back to it does not replay the animation.
    var entered by rememberSaveable(v.id) { mutableStateOf(false) }
    // Previews draw one frame: without this the card would still be invisible there.
    val still = entered || LocalInspectionMode.current
    val progress = remember(v.id) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(v.id) {
        entered = true
        progress.animateTo(1f, tween(ENTER_MS))
    }
    val appear = modifier.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * ENTER_OFFSET.toPx()
    }
    val cardModifier = appear.fillMaxWidth().semantics(mergeDescendants = true) {}
    // The clickable Card keeps the touch ripple inside its rounded corners.
    if (onClick != null) {
        Card(onClick = onClick, modifier = cardModifier.neonEdge()) { CheckContent(v) }
    } else {
        Card(cardModifier.neonEdge()) { CheckContent(v) }
    }
}

@Composable
private fun CheckContent(v: Check) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
        StateIcon(v.state)
        Column(Modifier.padding(start = 12.dp)) {
            Text(v.title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(v.summary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CheckCardPreview() {
    FarolTheme {
        CheckCard(
            v = Check("certificate", "SSL certificate", CheckState.OK, "Valid, expires in 90 days", ""),
            onClick = {},
        )
    }
}
