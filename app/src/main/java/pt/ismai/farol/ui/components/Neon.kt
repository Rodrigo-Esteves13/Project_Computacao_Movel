package pt.ismai.farol.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * A thin light edge that fades from the top-left corner, for the cards that carry information.
 * [accent] tints it (a state colour, for example); the theme's cyan is the default.
 */
@Composable
fun Modifier.neonEdge(accent: Color = MaterialTheme.colorScheme.secondary): Modifier = this.border(
    width = 1.dp,
    brush = Brush.linearGradient(listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.06f))),
    shape = MaterialTheme.shapes.medium,
)
