package pt.ismai.farol.ui.screens.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.stringResource
import pt.ismai.farol.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.components.color
import pt.ismai.farol.ui.components.stateForScore

/** Small version of ScoreGauge for lists: the number in a coloured circle and, under it, the verdict. */
@Composable
fun CompactScore(score: Int?, modifier: Modifier = Modifier) {
    val state = score?.let(::stateForScore) ?: CheckState.UNAVAILABLE
    val color = state.color()
    val verdict = stringResource(
        when (state) {
            CheckState.OK -> R.string.score_good
            CheckState.WARNING -> R.string.score_warning
            CheckState.FAIL -> R.string.score_critical
            CheckState.UNAVAILABLE -> R.string.state_unavailable
        },
    )
    Column(modifier.widthIn(min = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(52.dp).background(color.copy(alpha = 0.14f), CircleShape).border(2.dp, color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(score?.toString() ?: "—", color = color, style = MaterialTheme.typography.titleMedium)
        }
        Text(verdict, color = color, style = MaterialTheme.typography.labelMedium)
    }
}
