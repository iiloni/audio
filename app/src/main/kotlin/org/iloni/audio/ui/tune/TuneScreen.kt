package org.iloni.audio.ui.tune

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.visualizer.SpectrumFrame

/** From this width of the window on, the graph stays on the left (docs/spec.md, 5.1). */
private val TWO_PANES_FROM = 600.dp

/** With less height than this, a graph that stays would leave too little of the cards. It scrolls with them instead. */
private val GRAPH_STAYS_FROM = 520.dp
private val GRAPH_HEIGHT = 200.dp
private val WIDEST_CARDS = 480.dp

/**
 * The graph and a card for each module: one above the other on compact windows, side by side on others.
 *
 * What the user would miss after folding or rotating is kept here, above both layouts.
 *
 * @param isSpectrumOn false without the microphone permission, which [onTurnSpectrumOn] then asks for
 * @param frame the spectrum now. It is only read where that does not compose everything again.
 */
@Composable
fun TuneScreen(
    state: TuneState,
    actions: TuneActions,
    isSpectrumOn: Boolean,
    onTurnSpectrumOn: () -> Unit,
    frame: () -> SpectrumFrame?,
    modifier: Modifier = Modifier,
) {
    var mode by rememberSaveable { mutableStateOf(GraphMode.Equalizer) }
    var open by rememberSaveable { mutableStateOf(FIRST_OPEN) }
    val scroll = rememberScrollState()
    val profileKey = (state as? TuneState.Editable)?.profileKey

    @Composable
    fun Graph(
        height: Dp?,
        canGrabAnywhere: Boolean,
        modifier: Modifier = Modifier,
    ) = key(profileKey) {
        GraphSection(
            state = state,
            actions = actions,
            mode = mode,
            onModeChange = { mode = it },
            isSpectrumOn = isSpectrumOn,
            onTurnSpectrumOn = onTurnSpectrumOn,
            frame = frame,
            canGrabAnywhere = canGrabAnywhere,
            graphHeight = height,
            modifier = modifier,
        )
    }

    @Composable
    fun ColumnScope.Cards() =
        when (state) {
            is TuneState.Editable -> {
                if (state.isUnsaved) Notice(stringResource(R.string.tune_unsaved))
                Module.entries.forEach { module ->
                    val fold = Fold(module in open) { isOpen -> open = if (isOpen) open + module else open - module }
                    key(profileKey, module) { ModuleOf(module, state, actions, fold) }
                }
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

    val isWide = LocalWindowInfo.current.containerDpSize.width >= TWO_PANES_FROM
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val height = maxHeight
        if (isWide) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Graph(
                    height = null,
                    canGrabAnywhere = true,
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(bottom = 16.dp),
                )
                Column(
                    modifier =
                        Modifier
                            .width((this@BoxWithConstraints.maxWidth / 2).coerceAtMost(WIDEST_CARDS))
                            .verticalScroll(scroll)
                            .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Cards()
                }
            }
        } else {
            val stays = height >= GRAPH_STAYS_FROM
            Column(
                modifier = if (stays) Modifier else Modifier.verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Graph(GRAPH_HEIGHT, canGrabAnywhere = stays, Modifier.padding(horizontal = 16.dp))
                Column(
                    modifier =
                        (if (stays) Modifier.weight(1f).verticalScroll(scroll) else Modifier)
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Cards()
                }
            }
        }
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
