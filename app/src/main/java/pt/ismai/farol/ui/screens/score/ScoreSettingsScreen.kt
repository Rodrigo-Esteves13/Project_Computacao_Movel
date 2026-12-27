package pt.ismai.farol.ui.screens.score

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.selected
import kotlinx.coroutines.launch
import pt.ismai.farol.ui.components.rememberFeedback
import pt.ismai.farol.ui.components.Cue
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.domain.Checks
import pt.ismai.farol.domain.RuleGroup
import pt.ismai.farol.domain.ScoreRule
import pt.ismai.farol.domain.ScoreSettings
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.ConfirmDialog
import pt.ismai.farol.ui.screens.common.readableWidth

private val SPACING = 16.dp
/** A finger moves a weight 0.5% at a time (5 tenths) and a cap one point at a time. */
private const val WEIGHT_DRAG_STEP = 5
private const val CAP_DRAG_STEP = 1
private const val SHORT_SCREEN_DP = 450

private data class PresetOption(
    @StringRes val label: Int,
    @StringRes val about: Int,
    val settings: ScoreSettings,
)

private val PRESET_OPTIONS = listOf(
    PresetOption(R.string.score_preset_recommended, R.string.score_preset_recommended_about, ScoreSettings.RECOMMENDED),
    PresetOption(R.string.score_preset_simple, R.string.score_preset_simple_about, ScoreSettings.SIMPLE),
    PresetOption(R.string.score_preset_technical, R.string.score_preset_technical_about, ScoreSettings.TECHNICAL),
    PresetOption(R.string.score_preset_strict, R.string.score_preset_strict_about, ScoreSettings.STRICT),
    PresetOption(R.string.score_preset_no_limits, R.string.score_preset_no_limits_about, ScoreSettings.NO_LIMITS),
)

private data class WeightSliderSpec(
    val id: String,
    @StringRes val label: Int,
    @StringRes val note: Int,
    val group: RuleGroup,
    val value: (ScoreSettings) -> Int,
)

private val WEIGHT_SLIDERS = listOf(
    WeightSliderSpec(
        CheckId.CERTIFICATE,
        Checks.titleRes(CheckId.CERTIFICATE) ?: R.string.score_settings_title,
        R.string.score_note_certificate,
        RuleGroup.CERTIFICATE,
    ) { it.certificate },
    WeightSliderSpec(
        CheckId.AGE,
        Checks.titleRes(CheckId.AGE) ?: R.string.score_settings_title,
        R.string.score_note_age,
        RuleGroup.AGE,
    ) { it.age },
    WeightSliderSpec(
        CheckId.HEADERS,
        Checks.titleRes(CheckId.HEADERS) ?: R.string.score_settings_title,
        R.string.score_note_headers,
        RuleGroup.HEADERS,
    ) { it.headers },
    WeightSliderSpec(
        CheckId.EMAIL,
        Checks.titleRes(CheckId.EMAIL) ?: R.string.score_settings_title,
        R.string.score_note_email,
        RuleGroup.EMAIL,
    ) { it.email },
    WeightSliderSpec(
        CheckId.EXPOSURE,
        Checks.titleRes(CheckId.EXPOSURE) ?: R.string.score_settings_title,
        R.string.score_note_exposure,
        RuleGroup.EXPOSURE,
    ) { it.exposure },
    WeightSliderSpec(
        CheckId.REPUTATION,
        Checks.titleRes(CheckId.REPUTATION) ?: R.string.score_settings_title,
        R.string.score_note_reputation,
        RuleGroup.REPUTATION,
    ) { it.reputation },
)

private data class CapSliderSpec(
    val id: String,
    @StringRes val label: Int,
    val recommended: Int,
    val value: (ScoreSettings) -> Int,
)

private val CAP_SLIDERS = listOf(
    CapSliderSpec(
        CheckId.CERTIFICATE,
        R.string.score_cap_certificate,
        ScoreSettings.RECOMMENDED.capCertificate,
    ) { it.capCertificate },
    CapSliderSpec(
        CheckId.EXPOSURE,
        R.string.score_cap_exposure,
        ScoreSettings.RECOMMENDED.capExposure,
    ) { it.capExposure },
    CapSliderSpec(
        CheckId.REPUTATION,
        R.string.score_cap_reputation,
        ScoreSettings.RECOMMENDED.capReputation,
    ) { it.capReputation },
    CapSliderSpec(
        CheckId.REDIRECT,
        R.string.score_cap_redirect,
        ScoreSettings.RECOMMENDED.capRedirect,
    ) { it.capRedirect },
)

@Composable
fun ScoreSettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: ScoreSettingsViewModel = viewModel(factory = ScoreSettingsViewModel.factory(container))
    val draft by vm.draft.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val savedTick by vm.savedTick.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val savedMessage = stringResource(R.string.score_saved)
    var confirmingCaps by rememberSaveable { mutableStateOf(false) }
    var confirmingLeave by rememberSaveable { mutableStateOf(false) }
    // Leaving with changes that were not saved asks first (the system back gesture too).
    val unsaved = saved != null && draft != saved
    BackHandler(enabled = unsaved) { confirmingLeave = true }

    val feedback = rememberFeedback()
    // Its own scope: consuming the event restarts the effect, which would cancel the snackbar.
    val scope = rememberCoroutineScope()
    LaunchedEffect(savedTick) {
        if (savedTick > 0) {
            feedback.play(Cue.SUCCESS)
            scope.launch { snackbarHostState.showSnackbar(savedMessage, duration = SnackbarDuration.Short) }
            vm.onSavedShown()
        }
    }
    val saveFailed by vm.saveFailed.collectAsStateWithLifecycle()
    val failedMessage = stringResource(R.string.score_save_failed)
    LaunchedEffect(saveFailed) {
        if (saveFailed) {
            scope.launch { snackbarHostState.showSnackbar(failedMessage) }
            vm.onSaveFailedShown()
        }
    }

    // On a short screen (landscape) a fixed bar would cover the sliders: it then scrolls with them.
    val short = LocalConfiguration.current.screenHeightDp < SHORT_SCREEN_DP
    val bottomBar: @Composable () -> Unit = {
        ScoreBottomBar(
            draft = draft,
            canSave = draft.isValid && draft != saved,
            onRebalance = { feedback.play(Cue.TAP); vm.rebalance() },
            onSave = { if (draft.isMoreLenient) confirmingCaps = true else vm.save() },
        )
    }

    Scaffold(
        topBar = {
            BackTopBar(
                stringResource(R.string.score_settings_title),
                onBack = { if (unsaved) confirmingLeave = true else onBack() },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = { if (saved != null && !short) bottomBar() },
    ) { padding ->
        if (saved == null) {
            Box(Modifier.padding(padding).fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                Modifier
                    .padding(padding)
                    .readableWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(SPACING),
                verticalArrangement = Arrangement.spacedBy(SPACING),
            ) {
                PresetsSection(draft) { feedback.play(Cue.TAP); vm.applyPreset(it) }
                WhyRecommendedCard()
                WeightsSection(draft, vm::setWeight) { group -> CheckRules(draft.rules, group, vm::setRule, vm::setPorts) }
                LevelsSection(draft.rules, vm::setRule)
                CriticalLimitsSection(draft, vm::setCap, vm::setRule) { feedback.play(Cue.TAP); vm.setLimitsOn(it) }
                if (short) bottomBar()
            }
        }
    }

    if (confirmingLeave) {
        ConfirmDialog(
            title = R.string.score_leave_title,
            target = stringResource(R.string.score_leave_text),
            onConfirm = {
                confirmingLeave = false
                onBack()
            },
            onCancel = { confirmingLeave = false },
            confirmLabel = R.string.score_leave_confirm,
        )
    }

    if (confirmingCaps) {
        ConfirmDialog(
            title = R.string.score_cap_confirm_title,
            target = stringResource(R.string.score_cap_confirm_text),
            onConfirm = {
                confirmingCaps = false
                vm.save()
            },
            onCancel = { confirmingCaps = false },
            confirmLabel = R.string.score_save,
        )
    }
}

@Composable
private fun PresetsSection(draft: ScoreSettings, onApply: (ScoreSettings) -> Unit) {
    SectionTitle(R.string.score_presets_title)
    // Not the round ends of a button: with a large font there are many lines, and they cut the letters.
    val shape = MaterialTheme.shapes.large
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PRESET_OPTIONS.forEach { preset ->
            val isSelected = draft == preset.settings
            // The check mark and the semantics say which one is on: the fill alone is too faint.
            val modifier = Modifier.fillMaxWidth().semantics { selected = isSelected }
            if (isSelected) {
                FilledTonalButton(onClick = { onApply(preset.settings) }, modifier = modifier, shape = shape) {
                    Icon(Icons.Filled.Check, contentDescription = null, Modifier.padding(end = 8.dp))
                    PresetText(preset)
                }
            } else {
                OutlinedButton(onClick = { onApply(preset.settings) }, modifier = modifier, shape = shape) {
                    PresetText(preset)
                }
            }
        }
    }
    Text(stringResource(R.string.score_presets_note), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun RowScope.PresetText(preset: PresetOption) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(preset.label))
        Text(stringResource(preset.about), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun WhyRecommendedCard() {
    Card(Modifier.fillMaxWidth().neonEdge()) {
        Column(Modifier.padding(SPACING), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.score_why_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.score_why_body), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A weight as the language of the texts writes it: 21.8 in English, 21,8 in Portuguese. */
@Composable
internal fun weightFormat(): (Int) -> String {
    val mark = stringResource(R.string.score_decimal_mark)
    return { tenths -> ScoreSettings.format(tenths).replace(".", mark) }
}

@Composable
private fun WeightsSection(
    draft: ScoreSettings,
    onWeightChange: (String, Int) -> Unit,
    rulesOf: @Composable (RuleGroup) -> Unit,
) {
    SectionTitle(R.string.score_weights_title)
    val format = weightFormat()
    WEIGHT_SLIDERS.forEach { spec ->
        val value = spec.value(draft)
        val label = stringResource(spec.label)
        val contentDesc = stringResource(R.string.score_weight_slider_cd, label)
        val stateDesc = stringResource(R.string.score_weight_slider_state, format(value))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SliderHeader(label) {
                NumberField(
                    value = value,
                    format = format,
                    parse = ScoreSettings::parse,
                    max = ScoreSettings.TOTAL,
                    allowDecimal = true,
                    suffix = "%",
                    contentDescription = stringResource(R.string.score_value_field_cd, label),
                    onValueChange = { onWeightChange(spec.id, it) },
                )
            }
            SteppedSlider(
                value = value,
                max = ScoreSettings.TOTAL,
                step = WEIGHT_DRAG_STEP,
                onValueChange = { onWeightChange(spec.id, it) },
                contentDescription = contentDesc,
                stateDescription = stateDesc,
            )
            Text(stringResource(spec.note, *noteNumbers(draft.rules, spec.group)), style = MaterialTheme.typography.bodySmall)
            if (value == 0) {
                Text(
                    stringResource(R.string.score_weight_zero_warning),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            rulesOf(spec.group)
        }
    }
}

@Composable
private fun CriticalLimitsSection(
    draft: ScoreSettings,
    onCapChange: (String, Int) -> Unit,
    onRuleChange: (ScoreRule, Int) -> Unit,
    onLimitsOn: (Boolean) -> Unit,
) {
    SectionTitle(R.string.score_caps_title)
    Text(stringResource(R.string.score_caps_description), style = MaterialTheme.typography.bodyMedium)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(SPACING), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.score_caps_warning_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                stringResource(R.string.score_caps_warning_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
    val on = draft.rules.limitsOn
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onLimitsOn).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.score_limits_on), Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
        Switch(checked = on, onCheckedChange = null)
    }
    if (!on) {
        Text(
            stringResource(R.string.score_limits_off_warning),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    CAP_SLIDERS.forEach { spec ->
        CapSlider(stringResource(spec.label), spec.value(draft), spec.recommended) { onCapChange(spec.id, it) }
    }
    ScoreRule.entries.filter { it.group == RuleGroup.LIMITS }.forEach { rule ->
        CapSlider(
            stringResource(rule.label), draft.rules[rule], rule.default,
            note = if (rule in ScoreRule.BELOW_GOOD) R.string.score_cap_below_good else null,
        ) { onRuleChange(rule, it) }
    }
}

@Composable
private fun CapSlider(
    label: String,
    value: Int,
    recommended: Int,
    @StringRes note: Int? = null,
    onValueChange: (Int) -> Unit,
) {
    val off = value == ScoreSettings.MAX_CAP
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SliderHeader(label) {
            NumberField(
                value = value,
                format = Int::toString,
                parse = String::toIntOrNull,
                max = ScoreSettings.MAX_CAP,
                allowDecimal = false,
                suffix = "",
                contentDescription = stringResource(R.string.score_value_field_cd, label),
                onValueChange = onValueChange,
            )
        }
        if (off) Text(stringResource(R.string.score_cap_value_off), style = MaterialTheme.typography.bodySmall)
        if (note != null && !off) Text(stringResource(note), style = MaterialTheme.typography.bodySmall)
        SteppedSlider(
            value = value,
            max = ScoreSettings.MAX_CAP,
            step = CAP_DRAG_STEP,
            onValueChange = onValueChange,
            contentDescription = stringResource(R.string.score_cap_slider_cd, label),
            stateDescription = if (off) {
                stringResource(R.string.score_cap_slider_state_off)
            } else {
                stringResource(R.string.score_cap_slider_state, value)
            },
        )
        if (value > recommended) {
            Text(
                stringResource(R.string.score_cap_above_recommended, recommended),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ScoreBottomBar(
    draft: ScoreSettings,
    canSave: Boolean,
    onRebalance: () -> Unit,
    onSave: () -> Unit,
) {
    val total = draft.total
    val validTotal = total == ScoreSettings.TOTAL
    val format = weightFormat()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = SPACING, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.score_total_label), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.score_percent, format(total)),
                    color = if (validTotal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (!validTotal) {
                val diff = kotlin.math.abs(total - ScoreSettings.TOTAL)
                val diffText = stringResource(
                    if (total > ScoreSettings.TOTAL) R.string.score_total_over else R.string.score_total_missing,
                    format(diff),
                )
                Text(
                    diffText,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onRebalance, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.score_rebalance))
                }
            }
            RulesProblem(draft.rules)
            Button(onClick = onSave, enabled = canSave, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.score_save))
            }
        }
    }
}

@Composable
internal fun SliderHeader(name: String, field: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
        field()
    }
}

/** The value written by hand. Only what [parse] accepts, up to [max], can be typed. */
@Composable
internal fun NumberField(
    value: Int,
    format: (Int) -> String,
    parse: (String) -> Int?,
    max: Int,
    allowDecimal: Boolean,
    suffix: String,
    contentDescription: String,
    onValueChange: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(format(value)) }
    // Rewritten only when the value changed elsewhere (slider, preset), never while it is typed.
    LaunchedEffect(value) {
        if ((parse(text) ?: 0) != value) text = format(value)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            val number = if (typed.isEmpty()) 0 else parse(typed)
            if (number != null && number <= max) {
                text = typed
                onValueChange(number)
            }
        },
        // Not contentDescription: on an editable field it replaces the value TalkBack reads.
        modifier = Modifier.width(112.dp).semantics {
            stateDescription = "$contentDescription: ${format(value)}$suffix"
        },
        singleLine = true,
        suffix = { Text(suffix) },
        textStyle = MaterialTheme.typography.titleSmall.copy(textAlign = TextAlign.End),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (allowDecimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
    )
}

@Composable
internal fun SteppedSlider(
    value: Int,
    max: Int,
    step: Int,
    onValueChange: (Int) -> Unit,
    contentDescription: String,
    stateDescription: String,
    min: Int = 0,
) {
    val feedback = rememberFeedback()
    Slider(
        value = value.coerceIn(min, max).toFloat(),
        // Snapped here rather than with `steps`, which would draw hundreds of tick marks.
        onValueChange = {
            val snapped = ((it / step).roundToInt() * step).coerceIn(min, max)
            if (snapped != value) feedback.play(Cue.TICK)
            onValueChange(snapped)
        },
        valueRange = min.toFloat()..max.toFloat(),
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                this.contentDescription = contentDescription
                this.stateDescription = stateDescription
            },
    )
}

@Composable
internal fun SectionTitle(@StringRes title: Int) {
    Text(
        stringResource(title),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}
