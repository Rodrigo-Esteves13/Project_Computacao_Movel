package pt.ismai.farol.ui.screens.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.domain.RuleGroup
import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreRules

/** Above this a finger moves the value five at a time: a whole year does not fit in a slider otherwise. */
private const val LONG_RANGE = 100
private const val LONG_STEP = 5

/** The numbers the note of a check mentions, in the order its text uses them. */
internal fun noteNumbers(rules: ScoreRules, group: RuleGroup): Array<Any> {
    fun of(vararg wanted: ScoreRule): Array<Any> = wanted.map { rules[it] }.toTypedArray()
    return when (group) {
        RuleGroup.CERTIFICATE -> of(
            ScoreRule.CERT_DAYS_SAFE, ScoreRule.CERT_DAYS_CRITICAL, ScoreRule.CERT_POINTS_MEDIUM, ScoreRule.CERT_POINTS_CRITICAL,
        )
        RuleGroup.AGE -> of(
            ScoreRule.AGE_DAYS_OLD, ScoreRule.AGE_DAYS_MEDIUM, ScoreRule.AGE_DAYS_YOUNG,
            ScoreRule.AGE_POINTS_MEDIUM, ScoreRule.AGE_POINTS_YOUNG,
        )
        RuleGroup.HEADERS -> of(
            ScoreRule.HEADER_HSTS, ScoreRule.HEADER_HSTS_WEAK, ScoreRule.HSTS_DAYS, ScoreRule.HEADER_CSP,
            ScoreRule.HEADER_CONTENT_TYPE, ScoreRule.HEADER_FRAME, ScoreRule.HEADER_REFERRER,
        )
        RuleGroup.EMAIL -> of(
            ScoreRule.EMAIL_SPF, ScoreRule.EMAIL_SPF_NEUTRAL, ScoreRule.EMAIL_DMARC, ScoreRule.EMAIL_POLICY,
            ScoreRule.EMAIL_POLICY_PARTIAL, ScoreRule.EMAIL_NO_MAIL,
        )
        RuleGroup.EXPOSURE -> of(ScoreRule.PORT_PENALTY, ScoreRule.CRITICAL_CVES)
        RuleGroup.REPUTATION -> of(
            ScoreRule.REPUTATION_SUSPICIOUS, ScoreRule.REPUTATION_FEW, ScoreRule.REPUTATION_FEW_ENGINES,
        )
        RuleGroup.LIMITS, RuleGroup.LEVELS -> emptyArray()
    }
}

/** The rules of one check, closed until asked for: most people only move the weights. */
@Composable
internal fun CheckRules(
    rules: ScoreRules,
    group: RuleGroup,
    onChange: (ScoreRule, Int) -> Unit,
    onPorts: (Set<Int>) -> Unit,
) {
    var open by rememberSaveable(group) { mutableStateOf(false) }
    val mine = ScoreRule.entries.filter { it.group == group }
    val changed = mine.any { rules[it] != it.default } ||
        (group == RuleGroup.EXPOSURE && rules.ports != ScoreRules.DEFAULT.ports)
    TextButton(onClick = { open = !open }) {
        val label = stringResource(if (open) R.string.score_rules_hide else R.string.score_rules_show)
        Text(if (changed) label + " " + stringResource(R.string.score_rules_changed) else label)
    }
    if (open) {
        Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            mine.forEach { RuleRow(rules, it, onChange) }
            if (group == RuleGroup.EXPOSURE) PortsField(rules, onPorts)
        }
    }
}

/** From which score an address is good or a warning, and how many answers a score needs. */
@Composable
internal fun LevelsSection(rules: ScoreRules, onChange: (ScoreRule, Int) -> Unit) {
    SectionTitle(R.string.score_levels_title)
    Text(
        stringResource(R.string.score_levels_description, rules[ScoreRule.WARNING_FROM], rules[ScoreRule.GOOD_FROM]),
        style = MaterialTheme.typography.bodyMedium,
    )
    ScoreRule.entries.filter { it.group == RuleGroup.LEVELS }.forEach { RuleRow(rules, it, onChange) }
}

@Composable
private fun RuleRow(rules: ScoreRules, rule: ScoreRule, onChange: (ScoreRule, Int) -> Unit) {
    val value = rules[rule]
    val label = stringResource(rule.label)
    Column {
        SliderHeader(label) {
            NumberField(
                value = value,
                format = Int::toString,
                parse = String::toIntOrNull,
                max = rule.max,
                allowDecimal = false,
                suffix = "",
                contentDescription = stringResource(R.string.score_value_field_cd, label),
                onValueChange = { onChange(rule, it) },
            )
        }
        SteppedSlider(
            value = value,
            min = rule.min,
            max = rule.max,
            step = if (rule.max > LONG_RANGE) LONG_STEP else 1,
            onValueChange = { onChange(rule, it) },
            contentDescription = label,
            stateDescription = value.toString(),
        )
        if (value != rule.default) {
            Text(stringResource(R.string.score_rule_recommended, rule.default), style = MaterialTheme.typography.bodySmall)
        }
        if (rule in rules.problems) {
            Text(
                problemText(rules, rule),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun PortsField(rules: ScoreRules, onChange: (Set<Int>) -> Unit) {
    val label = stringResource(R.string.rule_ports)
    var text by remember { mutableStateOf(rules.ports.joinToString(", ")) }
    // Rewritten only when a preset changed the ports, never while they are typed.
    LaunchedEffect(rules.ports) {
        if (ScoreRules.parsePorts(text) != rules.ports) text = rules.ports.joinToString(", ")
    }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            if (typed.all { it.isDigit() || it in " ,;" }) {
                text = typed
                onChange(ScoreRules.parsePorts(typed))
            }
        },
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = label },
        label = { Text(label) },
        supportingText = { Text(stringResource(R.string.rule_ports_help, ScoreRules.MAX_PORTS)) },
        isError = !rules.portsValid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
    )
}

/** Why the settings cannot be saved, when it is because of a rule that may be out of sight. */
@Composable
internal fun RulesProblem(rules: ScoreRules) {
    val rule = rules.problems.firstOrNull()
    val text = when {
        rule != null -> stringResource(rule.label) + ": " + problemText(rules, rule)
        !rules.portsValid -> stringResource(R.string.rule_ports) + ": " + stringResource(R.string.rule_ports_help, ScoreRules.MAX_PORTS)
        else -> return
    }
    Text(
        text,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun problemText(rules: ScoreRules, rule: ScoreRule): String {
    val above = ScoreRule.ORDER.firstOrNull { (low, high) -> low == rule && rules[low] > rules[high] }?.second
    return when {
        rules[rule] !in rule.min..rule.max -> stringResource(R.string.score_rule_range, rule.min, rule.max)
        above != null -> stringResource(R.string.score_rule_order, stringResource(above.label))
        else -> stringResource(R.string.score_rule_sum)
    }
}
