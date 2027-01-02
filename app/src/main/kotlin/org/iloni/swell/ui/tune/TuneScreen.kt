package org.iloni.swell.ui.tune

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.data.GraphSpan
import org.iloni.swell.visualizer.SpectrumFrame

/**
 * The graph and a card for each module: one above the other on compact windows. On others they are side by side, or the graph has
 * the full width and the cards are below it in columns, as the user chooses with [GraphWidthToggle].
 *
 * The cards are lines in a list. One at a time opens over the whole settings area, while the graph stays ([OpenCard]).
 *
 * What the user would miss after folding or rotating is kept here, above all layouts.
 *
 * @param isSpectrumOn false without the microphone permission, which [onTurnSpectrumOn] then asks for
 * @param frame the spectrum now. It is only read where that does not compose everything again.
 * @param spectrumDelay how late the spectrum is, for the user to set. Null without a spectrum.
 * @param isGraphWide the user's choice for windows that are not compact
 * @param graphSpanDb how many dB the graph has room for, up and down
 * @param insets what bars lie over
 * @param systemBottom what is left of that at the bottom while a card is open, when the toolbar is away
 * @param powerButton for the open card, if the toolbar has the other one
 * @param onCardOpenChange says whether a card is open, which needs the toolbar's room and should not be interrupted
 */
@Composable
fun TuneScreen(
    state: TuneState,
    actions: TuneActions,
    isSpectrumOn: Boolean,
    onTurnSpectrumOn: () -> Unit,
    frame: () -> SpectrumFrame?,
    isGraphWide: Boolean,
    onGraphWideChange: (isWide: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    graphSpanDb: Int = GraphSpan.DEFAULT_DB,
    onGraphSpanChange: (spanDb: Int) -> Unit = {},
    insets: PaddingValues = PaddingValues(),
    spectrumDelay: SpectrumDelay? = null,
    systemBottom: Dp = insets.calculateBottomPadding(),
    powerButton: (@Composable () -> Unit)? = null,
    onCardOpenChange: (isOpen: Boolean) -> Unit = {},
) {
    var isSettingDelay by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(GraphMode.Equalizer) }
    var open by rememberSaveable { mutableStateOf<Module?>(null) }
    val openCard = rememberOpenCard(open, onClose = { open = null })
    val shown = heldInBypass(state, isHeld = open != null || openCard.module != null)
    val profileKey = (shown as? TuneState.Editable)?.profileKey
    LaunchedEffect(shown is TuneState.Editable) {
        // For good, or it would open again by itself with the next profile.
        if (shown !is TuneState.Editable) open = null
    }
    val currentOnCardOpenChange by rememberUpdatedState(onCardOpenChange)
    LaunchedEffect(open != null) { currentOnCardOpenChange(open != null) }
    DisposableEffect(Unit) { onDispose { currentOnCardOpenChange(false) } }
    // Above the profile's key, so that it glides from one profile to the next.
    val line = remember { CurveLine() }
    val tracked = remember(line, actions) { line.listeningTo(actions) }
    // This one does not overshoot, which would show gains that nobody set.
    val motion = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(line, motion) { line.follow(motion) }

    // Here for the same reason.
    val stage = remember { Soundstage() }

    TuneLayout(
        isGraphWide = isGraphWide,
        insets = insets,
        systemBottom = systemBottom,
        openCard = openCard,
        graph = { arrangement ->
            key(profileKey) {
                GraphSection(
                    state = shown,
                    actions = tracked,
                    line = line,
                    stage = stage,
                    mode = mode,
                    onModeChange = { mode = it },
                    isSpectrumOn = isSpectrumOn,
                    onTurnSpectrumOn = onTurnSpectrumOn,
                    frame = frame,
                    spectrumDelay = spectrumDelay,
                    isSettingDelay = isSettingDelay,
                    onSettingDelayChange = { isSettingDelay = it },
                    arrangement = arrangement,
                    isGraphWide = isGraphWide,
                    onGraphWideChange = onGraphWideChange,
                    spanDb = graphSpanDb,
                    onSpanChange = onGraphSpanChange,
                )
            }
        },
        header = { Header(shown, tracked) },
        cards = { area ->
            if (shown is TuneState.Editable) {
                val place = area.copy(powerButton = powerButton)
                Module.entries.forEach { module ->
                    val fold =
                        Fold(
                            isOpen = open == module,
                            // The others can still be touched for a moment, but only one is meant.
                            onChange = { isOpen -> open = if (isOpen) open ?: module else null },
                            area = place,
                            moving = openCard.takeIf { it.module == module },
                            isBypassed = shown.isBypassed,
                        )
                    key(profileKey, module) {
                        // Read one column after the other, and not from side to side.
                        val order =
                            Modifier.semantics {
                                isTraversalGroup = true
                                traversalIndex = module.ordinal.toFloat()
                            }
                        Box(order, propagateMinConstraints = true) { ModuleOf(module, shown, tracked, fold) }
                    }
                }
            }
        },
        modifier = modifier,
    )
}

/**
 * [state], or while a card [isHeld] in Bypass what that is of: comparing the sound with and without processing belongs to
 * tuning, and would end it if the card went away.
 */
@Composable
private fun heldInBypass(
    state: TuneState,
    isHeld: Boolean,
): TuneState {
    var last by remember { mutableStateOf<TuneState.Editable?>(null) }
    val next = state as? TuneState.Editable ?: last?.takeIf { isHeld && state is TuneState.Bypass }
    SideEffect { last = next }
    return if (state is TuneState.Editable) state else next?.copy(isBypassed = true) ?: state
}

/** What there is to say about the profile, or in place of its cards. */
@Composable
private fun Header(
    state: TuneState,
    actions: TuneActions,
) = when (state) {
    is TuneState.Editable -> {
        if (state.isUnsaved) Notice(stringResource(R.string.tune_unsaved)) else Unit
    }

    is TuneState.Bypass -> {
        NothingToTune(
            title = stringResource(R.string.tune_bypass_title),
            text =
                stringResource(
                    if (state.hasProfiles) R.string.tune_bypass_text else R.string.tune_bypass_text_no_profiles,
                ),
            actions = actions,
            canCreate = !state.hasProfiles,
        )
    }

    TuneState.Unreadable -> {
        NothingToTune(
            title = stringResource(R.string.tune_unreadable_title),
            text = stringResource(R.string.tune_unreadable_text),
            actions = actions,
            canCreate = false,
        )
    }
}

@Composable
private fun ModuleOf(
    module: Module,
    state: TuneState.Editable,
    actions: TuneActions,
    fold: Fold,
) {
    val settings = state.settings
    when (module) {
        Module.AutoEq -> AutoEqCard(state, actions, fold)
        Module.GraphicEq -> GraphicEqCard(settings.graphicEq, actions, fold)
        Module.BassTuner -> BassTunerCard(settings.bassTuner, actions, fold)
        Module.BandDynamics -> BandDynamicsCard(state, actions, fold)
        Module.Limiter -> LimiterCard(settings.limiter, actions, fold)
        Module.Headroom -> HeadroomCard(settings.headroom, state.plan.headroom, actions, fold)
        Module.Balance -> BalanceCard(settings.balance, actions, fold)
    }
}

/** In place of the cards, for a profile that has nothing to change. */
@Composable
private fun NothingToTune(
    title: String,
    text: String,
    actions: TuneActions,
    canCreate: Boolean,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (canCreate) {
                Button(onClick = actions.onCreateProfile) { Text(stringResource(R.string.create_profile)) }
            } else {
                Button(onClick = actions.onChooseProfile) { Text(stringResource(R.string.tune_choose_profile)) }
            }
        }
    }
}
