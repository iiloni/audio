package org.iloni.audio.ui.tune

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.visualizer.SpectrumFrame

/**
 * The graph and a card for each module: one above the other on compact windows. On others they are side by side, or the graph has
 * the full width and the cards are below it in columns, as the user chooses with [GraphWidthToggle].
 *
 * What the user would miss after folding or rotating is kept here, above all layouts.
 *
 * @param isSpectrumOn false without the microphone permission, which [onTurnSpectrumOn] then asks for
 * @param frame the spectrum now. It is only read where that does not compose everything again.
 * @param spectrumDelay how late the spectrum is, for the user to set. Null without a spectrum.
 * @param isGraphWide the user's choice for windows that are not compact
 * @param insets what bars lie over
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
    insets: PaddingValues = PaddingValues(),
    spectrumDelay: SpectrumDelay? = null,
) {
    var isSettingDelay by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(GraphMode.Equalizer) }
    var open by rememberSaveable { mutableStateOf(FIRST_OPEN) }
    val places = rememberCardPlaces()
    val profileKey = (state as? TuneState.Editable)?.profileKey
    // Above the profile's key, so that it glides from one profile to the next.
    val line = remember { CurveLine() }
    val tracked = remember(line, actions) { line.listeningTo(actions) }
    // This one does not overshoot, which would show gains that nobody set.
    val motion = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(line, motion) { line.follow(motion) }

    TuneLayout(
        isGraphWide = isGraphWide,
        insets = insets,
        places = places,
        graph = { arrangement ->
            key(profileKey) {
                GraphSection(
                    state = state,
                    actions = tracked,
                    line = line,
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
                )
            }
        },
        header = { Header(state, tracked) },
        cards = {
            if (state is TuneState.Editable) {
                Module.entries.forEach { module ->
                    val fold =
                        Fold(module in open) { isOpen ->
                            open = if (isOpen) open + module else open - module
                            // Only here, as a card that is open already when the screen appears doesn't scroll.
                            if (isOpen) places.bringToTop(module) else places.stay()
                        }
                    key(profileKey, module) {
                        // Read one column after the other, and not from side to side.
                        val order =
                            Modifier.semantics {
                                isTraversalGroup = true
                                traversalIndex = module.ordinal.toFloat()
                            }
                        Box(order, propagateMinConstraints = true) { ModuleOf(module, state, tracked, fold) }
                    }
                }
            }
        },
        modifier = modifier,
    )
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
