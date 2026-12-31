package org.iloni.swell.ui.tune

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.iloni.swell.autoeq.AutoEqCatalog
import org.iloni.swell.autoeq.AutoEqEntry
import org.iloni.swell.autoeq.GraphicEqError
import org.iloni.swell.autoeq.GraphicEqImport
import org.iloni.swell.autoeq.GraphicEqImporter
import org.iloni.swell.autoeq.GraphicEqResult
import org.iloni.swell.autoeq.forProfile
import org.iloni.swell.data.ActiveTuning
import org.iloni.swell.data.GraphSpan
import org.iloni.swell.data.GraphWidth
import org.iloni.swell.data.ProfileEditor
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.SpectrumDelays
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.ControllerState
import org.iloni.swell.dsp.EffectLimits
import org.iloni.swell.dsp.plan
import org.iloni.swell.routing.DetectedOutput
import org.iloni.swell.routing.label
import org.iloni.swell.ui.Destination
import org.iloni.swell.ui.DestinationScaffold
import org.iloni.swell.ui.Storing
import org.iloni.swell.ui.autoeq.message
import org.iloni.swell.ui.hasRail
import org.iloni.swell.ui.rememberStoring
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.SpectrumSource
import org.iloni.swell.visualizer.heldBack

/** What Tune works with. */
@Immutable
class TuneSources(
    val editor: ProfileEditor,
    val catalog: AutoEqCatalog,
    val importCurve: suspend (Uri) -> GraphicEqImport,
    val spectrum: SpectrumSource,
    /** What the device was found to take. Nothing here changes an effect. */
    val effects: StateFlow<ControllerState>,
    val graphWidth: GraphWidth,
    val graphSpan: GraphSpan,
    /** What the sound plays on. Null while it is unknown. */
    val output: StateFlow<DetectedOutput?>,
    val spectrumDelays: SpectrumDelays,
) {
    /** The spectrum as late as the output's sound. */
    internal val spectrumInTime: Flow<SpectrumFrame?> =
        spectrum.frames.heldBack(
            combine(output, spectrumDelays.byOutput) { output, delays -> delays.of(output) }.distinctUntilChanged(),
        )
}

private fun Map<String, Int>.of(output: DetectedOutput?): Int = output?.let { this[it.key] } ?: 0

/** [TuneScreen] on the active profile. */
@Composable
fun TuneDestination(
    sources: TuneSources,
    onChooseProfile: () -> Unit,
    onCreateProfile: () -> Unit,
    modifier: Modifier = Modifier,
    /** The one in the toolbar, for where that is away. */
    powerButton: (@Composable () -> Unit)? = null,
    onCardOpenChange: (isOpen: Boolean) -> Unit = {},
    /** What the user should know before tuning. */
    notice: (@Composable () -> Unit)? = null,
) {
    val tuning by sources.editor.tuning.collectAsStateWithLifecycle()
    val isGraphWide by sources.graphWidth.isWide.collectAsStateWithLifecycle()
    val graphSpanDb by sources.graphSpan.db.collectAsStateWithLifecycle()
    val storing = rememberStoring()
    val access = rememberSpectrumAccess()
    val frame = spectrumWhileResumed(sources.spectrumInTime, access.isGranted)
    // The output can switch the profile while the user is choosing a curve, which is not meant for the next one.
    var choosingFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var importingFor by rememberSaveable { mutableStateOf<Long?>(null) }

    DestinationScaffold(Destination.Tune, modifier, notice) { insets ->
        val now = tuning ?: return@DestinationScaffold
        // Nothing until it is read, rather than show one layout and then the other.
        val isWide = isGraphWide ?: return@DestinationScaffold
        val spanDb = graphSpanDb ?: return@DestinationScaffold
        val profile = now as? ActiveTuning.Editable
        val curves = rememberCurveLoader(sources, profile?.id)
        val effects by sources.effects.collectAsStateWithLifecycle()
        val isUnsaved by sources.editor.isUnsaved.collectAsStateWithLifecycle()
        val state =
            when (now) {
                is ActiveTuning.Bypass -> {
                    TuneState.Bypass(now.hasProfiles)
                }

                ActiveTuning.Unreadable -> {
                    TuneState.Unreadable
                }

                is ActiveTuning.Editable -> {
                    val limits = effects.limits ?: EffectLimits.FULL
                    val plan = remember(now.settings, effects.rate, limits) { now.settings.plan(effects.rate, limits) }
                    TuneState.Editable(
                        settings = now.settings,
                        plan = plan,
                        limits = limits,
                        importError = curves.error,
                        sharedEqProfiles = now.sharedEqProfiles,
                        isUnsaved = isUnsaved,
                        profileKey = now.id,
                    )
                }
            }
        val picker =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null && profile != null && profile.id.value == importingFor) curves.import(uri)
            }
        val actions =
            remember(sources, profile?.id, curves, picker, onChooseProfile, onCreateProfile) {
                TuneActions(
                    onChange = { change -> profile?.let { sources.editor.change(it.id, change) } },
                    onDone = sources.editor::save,
                    onChooseHeadphones = { choosingFor = profile?.id?.value },
                    onImportCurve = {
                        importingFor = profile?.id?.value
                        picker.launch(GraphicEqImporter.MIME_TYPES)
                    },
                    onChooseProfile = onChooseProfile,
                    onCreateProfile = onCreateProfile,
                )
            }
        TuneScreen(
            state = state,
            actions = actions,
            isSpectrumOn = access.isGranted,
            onTurnSpectrumOn = access.request,
            frame = frame,
            spectrumDelay = if (access.isGranted) spectrumDelayOf(sources, storing) else null,
            isGraphWide = isWide,
            onGraphWideChange = { storing { sources.graphWidth.setWide(it) } },
            graphSpanDb = spanDb,
            onGraphSpanChange = { storing { sources.graphSpan.set(it) } },
            insets = insets,
            systemBottom = ScaffoldDefaults.contentWindowInsets.asPaddingValues().calculateBottomPadding(),
            powerButton = powerButton.takeUnless { hasRail() },
            onCardOpenChange = onCardOpenChange,
        )
        LaunchedEffect(profile?.id) {
            // For good, or it would open again by itself when that profile is back.
            if (choosingFor != profile?.id?.value) choosingFor = null
        }
        if (profile != null && profile.id.value == choosingFor) {
            HeadphonePickerSheet(sources.catalog, curves::load, onDismissRequest = { choosingFor = null })
        }
    }
}

@Composable
private fun spectrumDelayOf(
    sources: TuneSources,
    storing: Storing,
): SpectrumDelay {
    val output by sources.output.collectAsStateWithLifecycle()
    val delays by sources.spectrumDelays.byOutput.collectAsStateWithLifecycle()
    return SpectrumDelay(
        outputKey = output?.key,
        outputName = output?.label(LocalContext.current),
        delayMs = delays.of(output),
        onChange = { delayMs -> output?.let { sources.spectrumDelays.change(it.key, delayMs) } },
        onDone = { storing { sources.spectrumDelays.save() } },
    )
}

/** The latest frame. It listens only while the screen is resumed, and stops at once when it is not (docs/spec.md, 3.6). */
@Composable
private fun spectrumWhileResumed(
    frames: Flow<SpectrumFrame?>,
    isGranted: Boolean,
): () -> SpectrumFrame? {
    val latest = remember { mutableStateOf<SpectrumFrame?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(frames, isGranted, lifecycle) {
        if (!isGranted) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                frames.collect { latest.value = it }
            } finally {
                latest.value = null
            }
        }
    }
    return remember(latest) { { latest.value } }
}

/** Brings curves from the catalog and from files into the profile. */
private class CurveLoader(
    private val launch: (suspend () -> Unit) -> Unit,
    private val sources: TuneSources,
    private val profile: ProfileId?,
    private val messageOf: (GraphicEqError) -> String,
) {
    /** Why the last file was not imported. */
    var error by mutableStateOf<String?>(null)
        private set

    fun load(entry: AutoEqEntry) =
        launch {
            sources.catalog.curve(entry.id)?.let { apply(it.forProfile(entry)) }
        }

    fun import(uri: Uri) =
        launch {
            val import = sources.importCurve(uri)
            when (val result = import.result) {
                is GraphicEqResult.Success -> apply(result.curve.forProfile(import.name))
                is GraphicEqResult.Failure -> error = messageOf(result.error)
            }
        }

    /** Turns the module on as well: who picks a curve wants to hear it. The strength is the user's, and stays for other curves. */
    private fun apply(settings: AutoEqSettings) {
        error = null
        val id = profile ?: return
        sources.editor.change(id) { it.copy(autoEq = settings.copy(strengthPercent = it.autoEq.strengthPercent)) }
        sources.editor.save()
    }
}

@Composable
private fun rememberCurveLoader(
    sources: TuneSources,
    profile: ProfileId?,
): CurveLoader {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    return remember(sources, profile, resources, scope) {
        CurveLoader({ block -> scope.launch { block() } }, sources, profile) { it.message(resources) }
    }
}
