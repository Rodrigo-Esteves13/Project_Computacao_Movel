package pt.ismai.farol.ui.screens.result

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.ui.components.neonEdge

/** Checks about how the site is set up. They say little about whether a link is a scam. */
private val TECHNICAL = setOf(CheckId.HEADERS, CheckId.EMAIL, CheckId.EXPOSURE, CheckId.DNS_SIGNALS, CheckId.IP_OWNER)

/** An IP address only has technical checks, so nothing is set apart for it. */
internal fun isTechnical(id: String, type: TargetType): Boolean = type == TargetType.DOMAIN && id in TECHNICAL

/** Known flaws in the server hold the whole score down: that reason is never folded away. */
internal fun isTechnical(check: Check, type: TargetType): Boolean =
    isTechnical(check.id, type) && !(check.id == CheckId.EXPOSURE && check.state == CheckState.FAIL)

/** Opens and closes the technical checks, and says without opening whether one needs attention. */
@Composable
internal fun TechnicalHeader(checks: List<Check>, open: Boolean, onChange: (Boolean) -> Unit) {
    val attention = checks.count { it.state == CheckState.WARNING || it.state == CheckState.FAIL }
    Card(Modifier.fillMaxWidth().neonEdge()) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                .toggleable(open, role = Role.Button, onValueChange = onChange).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.result_technical_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(stringResource(R.string.result_technical_text), style = MaterialTheme.typography.bodyMedium)
                if (attention > 0) {
                    Text(
                        pluralStringResource(R.plurals.result_technical_attention, attention, attention),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
    }
}
