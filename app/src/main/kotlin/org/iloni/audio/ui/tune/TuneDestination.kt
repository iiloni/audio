package org.iloni.audio.ui.tune

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.iloni.audio.autoeq.AutoEqCatalog
import org.iloni.audio.autoeq.AutoEqEntry
import org.iloni.audio.autoeq.GraphicEqError
import org.iloni.audio.autoeq.GraphicEqImport
import org.iloni.audio.autoeq.GraphicEqImporter
import org.iloni.audio.autoeq.GraphicEqResult
import org.iloni.audio.autoeq.forProfile
import org.iloni.audio.data.ActiveTuning
import org.iloni.audio.data.GraphWidth
import org.iloni.audio.data.ProfileEditor
import org.iloni.audio.data.ProfileId
import org.iloni.audio.dsp.AutoEqSettings
import org.iloni.audio.dsp.ControllerState
import org.iloni.audio.dsp.EffectLimits
import org.iloni.audio.dsp.plan
import org.iloni.audio.ui.Destination
import org.iloni.audio.ui.DestinationScaffold
import org.iloni.audio.ui.autoeq.message
import org.iloni.audio.ui.rememberStoring
import org.iloni.audio.visualizer.SpectrumFrame
import org.iloni.audio.visualizer.SpectrumSource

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
)

/** [TuneScreen] on the active profile. */
@Composable
fun TuneDestination(
    sources: TuneSources,
    onChooseProfile: () -> Unit,
    onCreateProfile: () -> Unit,
    modifier: Modifier = Modifier,
    /** What the user should know before tuning. */
    notice: (@Composable () -> Unit)? = null,
) {
    val tuning by sources.editor.tuning.collectAsStateWithLifecycle()
    val isGraphWide by sources.graphWidth.isWide.collectAsStateWithLifecycle()
    val storing = rememberStoring()
    val access = rememberSpectrumAccess()
    val frame = spectrumWhileResumed(sources.spectrum, access.isGranted)
    // The output can switch the profile while the user is choosing a curve, which is not meant for the next one.
    var choosingFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var importingFor by rememberSaveable { mutableStateOf<Long?>(null) }

    DestinationScaffold(
        destination = Destination.Tune,
        modifier = modifier,
        notice = notice,
        actions = {
            isGraphWide?.let { isWide ->
                GraphWidthToggle(isWide, onChange = { storing { sources.graphWidth.setWide(it) } })
            }
        },
    ) { insets ->
        val now = tuning ?: return@DestinationScaffold
        // Nothing until it is read, rather than show one layout and then the other.
        val isWide = isGraphWide ?: return@DestinationScaffold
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
                    TuneState.Editable(now.settings, plan, limits, curves.error, isUnsaved, now.id)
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
            isGraphWide = isWide,
            modifier = Modifier.padding(insets).consumeWindowInsets(insets),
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

/** The latest frame. It listens only while the screen is resumed, and stops at once when it is not (docs/spec.md, 3.6). */
@Composable
private fun spectrumWhileResumed(
    source: SpectrumSource,
    isGranted: Boolean,
): () -> SpectrumFrame? {
    val latest = remember { mutableStateOf<SpectrumFrame?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(source, isGranted, lifecycle) {
        if (!isGranted) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                source.frames.collect { latest.value = it }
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

    /** Turns the module on as well: who picks a curve wants to hear it. */
    private fun apply(settings: AutoEqSettings) {
        error = null
        val id = profile ?: return
        sources.editor.change(id) { it.copy(autoEq = settings) }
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
