package org.iloni.audio.ui.tune

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.ui.BringIntoViewClearOf
import org.iloni.audio.ui.Touches
import org.iloni.audio.ui.noticeTouches
import kotlin.math.roundToInt

/** Where a card is: a line in the list, or open over the whole settings area. */
@Immutable
data class Fold(
    val isOpen: Boolean,
    val onChange: (isOpen: Boolean) -> Unit,
    /** What the open card has. The same for all of them. */
    val area: OpenArea = OpenArea(),
    /** Null while the card is in the list. It is not yet, or no longer, where [isOpen] wants it while it moves. */
    val moving: OpenCard? = null,
    /** Nothing of the profile is heard, so there is nothing to change either. */
    val isBypassed: Boolean = false,
)

/** The settings area as an open card fills it. */
@Immutable
data class OpenArea(
    val width: Dp = 0.dp,
    /** At least what a card has there, in the list and on the way. */
    val widest: Dp = width,
    /** How much bars cover at its foot if it goes on to the edges of the window. Null if there is a margin around it. */
    val toEdge: Dp? = null,
    /** What the toolbar has otherwise, which is away while a card is open. Null beside a rail, which stays. */
    val powerButton: (@Composable () -> Unit)? = null,
)

/** The switch of a module, for those that have one. */
@Immutable
data class ModuleSwitch(
    val isOn: Boolean,
    val onChange: (isOn: Boolean) -> Unit,
)

/**
 * One module: what it is, what it is set to and its switch. In the list that is all. Open, it is as large as its place makes
 * it, and has its controls below the heading, which scroll if they do not fit. It is one composition in both and on the way.
 *
 * @param state what it is set to, in a few words, and never what the module does. That belongs in [help], like everything
 * else that explains.
 * @param openStateLines how many lines [state] may take while the card is open. Another line would move a slider that is
 * being dragged, and the controls show the same.
 * @param help the content of a [HelpDialog]
 * @param warning shown in the list and on the open card
 * @param listWarning a warning that the open card has beside what it is about
 * @param content one [ControlColumns]
 */
@Composable
fun ModuleCard(
    title: String,
    state: String,
    fold: Fold,
    help: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    openStateLines: Int = 1,
    switch: ModuleSwitch? = null,
    warning: String? = null,
    listWarning: String? = null,
    content: @Composable () -> Unit,
) {
    var isHelpOpen by rememberSaveable { mutableStateOf(false) }
    if (isHelpOpen) HelpDialog(title, onDismiss = { isHelpOpen = false }, content = help)
    val moving = fold.moving
    val touches = remember { Touches() }
    val steadyWarning = steady(warning, touches)
    val policy = remember(moving) { CardPolicy(moving) }
    Layout(
        contents =
            listOf(
                {
                    CardHeading(
                        title = title,
                        state = if (fold.isBypassed) stringResource(R.string.bypassed) else state,
                        stateLines = if (fold.isOpen) openStateLines else Int.MAX_VALUE,
                        fold = fold,
                        switch = switch,
                        onHelp = { isHelpOpen = true },
                    )
                },
                { if (steadyWarning != null) Notice(steadyWarning, Modifier.padding(vertical = 8.dp)) },
                { if (listWarning != null) Notice(listWarning, Modifier.padding(vertical = 8.dp)) },
                { if (moving != null) Controls(fold.area.toEdge, touches, content) },
            ),
        modifier =
            modifier
                .fillMaxWidth()
                .cardShape(moving, isToEdge = fold.area.toEdge != null)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .noticeTouches(touches),
        measurePolicy = policy,
    )
}

/** Every corner is round in the list. An open card that ends where the window does has no corners there. */
@Composable
private fun Modifier.cardShape(
    moving: OpenCard?,
    isToEdge: Boolean,
): Modifier {
    if (moving == null || !isToEdge) return clip(MaterialTheme.shapes.extraLarge)
    return graphicsLayer {
        val bottom = CORNER * (1 - moving.progress)
        shape = RoundedCornerShape(CORNER, CORNER, bottom, bottom)
        clip = true
    }
}

/** The heading, warnings and controls below each other. Its height for a given width is always that in the list. */
private class CardPolicy(
    private val moving: OpenCard?,
) : MultiContentMeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<List<Measurable>>,
        constraints: Constraints,
    ): MeasureResult {
        val (headings, warnings, listWarnings, controls) = measurables
        val progress = moving?.progress ?: 0f
        val side = PADDING.roundToPx()
        val inner = Constraints.fixedWidth((constraints.maxWidth - 2 * side).coerceAtLeast(0))
        val heading = headings.single().measure(inner)
        val warning = warnings.singleOrNull()?.measure(inner)
        val listWarning = listWarnings.singleOrNull()?.measure(inner)
        val warningTop = CARD_TOP.roundToPx() + heading.height
        val listWarningTop = warningTop + (warning?.height ?: 0)
        val controlsTop = listWarningTop + ((listWarning?.height ?: 0) * (1 - progress)).roundToInt()
        val open =
            controls.singleOrNull()?.measure(
                Constraints.fixed(moving!!.size.width, (moving.size.height - controlsTop).coerceAtLeast(0)),
            )
        val height = if (open == null) controlsTop + CARD_TOP.roundToPx() else constraints.maxHeight
        return layout(constraints.maxWidth, height) {
            heading.placeRelative(side, CARD_TOP.roundToPx())
            warning?.placeRelative(side, warningTop)
            if (progress < 1) listWarning?.placeRelativeWithLayer(side, listWarningTop) { alpha = 1 - progress }
            open?.placeRelativeWithLayer(0, controlsTop) { alpha = CONTROLS_FROM.shareUntilOne(progress) }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<List<IntrinsicMeasurable>>,
        width: Int,
    ): Int {
        val inner = (width - 2 * PADDING.roundToPx()).coerceAtLeast(0)
        // All but the controls.
        return measurables.dropLast(1).flatten().sumOf { it.maxIntrinsicHeight(inner) } + 2 * CARD_TOP.roundToPx()
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<List<IntrinsicMeasurable>>,
        width: Int,
    ): Int = maxIntrinsicHeight(measurables, width)
}

/** What fades in after this much of the way: none of it before, and all of it at the end. */
private fun Float.shareUntilOne(progress: Float) = ((progress - this) / (1 - this)).coerceIn(0f, 1f)

@Composable
private fun Controls(
    toEdge: Dp?,
    touches: Touches,
    content: @Composable () -> Unit,
) {
    val foot = (toEdge ?: 0.dp) + 8.dp
    BringIntoViewClearOf(top = 0.dp, bottom = foot) {
        CompositionLocalProvider(LocalCardTouches provides touches) {
            Box(
                modifier =
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(start = PADDING, top = 4.dp, end = PADDING, bottom = foot),
                propagateMinConstraints = true,
            ) {
                content()
            }
        }
    }
}

private val LocalCardTouches = staticCompositionLocalOf<Touches?> { null }

/**
 * [value], or what it was when a finger went down on the card, until that is up. For what would move the control under the
 * finger when it comes, goes or becomes higher.
 */
@Composable
internal fun <T> steady(
    value: T,
    touches: Touches? = LocalCardTouches.current,
): T {
    val shown = remember { mutableStateOf(value) }
    if (touches?.isTouched != true) shown.value = value
    return shown.value
}

/**
 * The part of a card that is always there. A tap on it opens the card, or closes it again. The button for help is right after
 * the title, and the one for power before the switch. What has no room there, as with very large text, is in a second line.
 */
@Composable
private fun CardHeading(
    title: String,
    state: String,
    stateLines: Int,
    fold: Fold,
    switch: ModuleSwitch?,
    onHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val moving = fold.moving
    val besideTitle = helpBesideTitle(title)
    // The card would cut off what is above it, and with that a part of what can be touched.
    val lowered = (-besideTitle.y - CARD_TOP).coerceAtLeast(0.dp)
    val policy =
        remember(moving, besideTitle, lowered) { HeadingPolicy(moving, besideTitle.x, besideTitle.y + lowered) }
    Layout(
        contents =
            listOf(
                { HeadingText(title, state, stateLines, fold) },
                {
                    if (switch != null) {
                        val description = stringResource(R.string.module_switch, title)
                        Switch(
                            checked = switch.isOn,
                            onCheckedChange = switch.onChange,
                            modifier = Modifier.semantics { contentDescription = description },
                            enabled = !fold.isBypassed,
                        )
                    }
                },
                { if (moving != null) fold.area.powerButton?.invoke() },
                { if (moving != null) HelpButton(title, onHelp, iconOffset = -lowered) },
            ),
        modifier = modifier,
        measurePolicy = policy,
    )
}

private class HeadingPolicy(
    private val moving: OpenCard?,
    private val helpX: Dp,
    private val helpY: Dp,
) : MultiContentMeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<List<Measurable>>,
        constraints: Constraints,
    ): MeasureResult {
        val (texts, switches, powers, helps) = measurables
        val progress = moving?.progress ?: 0f
        val width = constraints.maxWidth
        val gap = GAP.roundToPx()
        val loose = Constraints()
        val switch = switches.singleOrNull()?.measure(loose)
        val power = powers.singleOrNull()?.measure(loose)
        val help = helps.singleOrNull()?.measure(loose)
        val room = width - (switch?.let { it.width + gap } ?: 0)
        val powerWidth = power?.let { it.width + gap } ?: 0
        val text = texts.single()
        // Not where the title would need another line for it. The line below can have the button for help too.
        val titleEnd = (helpX + (HELP_TARGET - HELP_ICON) / 2 - HELP_GAP).roundToPx()
        val isPowerBeside = room - powerWidth >= titleEnd
        // Makes way for the button as that comes.
        val taken = if (isPowerBeside) (powerWidth * progress).roundToInt() else 0
        val textPlaced = text.measure(Constraints.fixedWidth((room - taken).coerceAtLeast(0)))
        val isHelpBeside = (helpX + HELP_ICON + (HELP_TARGET - HELP_ICON) / 2).roundToPx() <= room - taken
        val line = maxOf(textPlaced.height, switch?.height ?: 0)
        val below = listOfNotNull(help.takeUnless { isHelpBeside }, power.takeUnless { isPowerBeside })
        val height = line + ((below.maxOfOrNull { it.height } ?: 0) * progress).roundToInt()
        return layout(width, height) {
            textPlaced.placeRelative(0, (line - textPlaced.height) / 2)
            switch?.placeRelative(width - switch.width, (line - switch.height) / 2)
            if (progress == 0f) return@layout
            if (isHelpBeside) help?.placeRelativeWithLayer(helpX.roundToPx(), helpY.roundToPx()) { alpha = progress }
            if (isPowerBeside && power != null) {
                power.placeRelativeWithLayer(room - power.width, (line - power.height) / 2) { alpha = progress }
            }
            var x = width
            below.asReversed().forEach {
                x -= it.width
                it.placeRelativeWithLayer(x, line) { alpha = progress }
                x -= gap
            }
        }
    }

    /** In the list, without what only an open card has. */
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<List<IntrinsicMeasurable>>,
        width: Int,
    ): Int {
        val (texts, switches) = measurables
        val switch = switches.singleOrNull()
        val room = width - (switch?.let { it.maxIntrinsicWidth(Constraints.Infinity) + GAP.roundToPx() } ?: 0)
        return maxOf(
            texts.single().maxIntrinsicHeight(room.coerceAtLeast(0)),
            switch?.maxIntrinsicHeight(Constraints.Infinity) ?: 0,
        )
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<List<IntrinsicMeasurable>>,
        width: Int,
    ): Int = maxIntrinsicHeight(measurables, width)
}

/** Where the button for help is in the heading: right after the title, and in the middle of its line. */
@Composable
private fun helpBesideTitle(title: String): DpOffset {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleMedium
    val density = LocalDensity.current
    return remember(title, style, density, measurer) {
        val size = measurer.measure(title, style, maxLines = 1).size
        with(density) {
            DpOffset(
                x = ARROW + GAP + size.width.toDp() + HELP_GAP - (HELP_TARGET - HELP_ICON) / 2,
                y = HEADING_TOP + size.height.toDp() / 2 - HELP_TARGET / 2,
            )
        }
    }
}

@Composable
private fun HeadingText(
    title: String,
    state: String,
    stateLines: Int,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    val moving = fold.moving
    val focus = remember { FocusRequester() }
    KeepFocus(fold.isOpen, focus)
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .focusRequester(focus)
                .clip(MaterialTheme.shapes.medium)
                .clickable(
                    interactionSource = interactions,
                    indication = null,
                    onClickLabel =
                        stringResource(if (fold.isOpen) R.string.module_close else R.string.module_open),
                    role = Role.Button,
                ) { fold.onChange(!fold.isOpen) }
                .heightIn(min = 56.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.matchParentSize().asWideAs(fold.area.widest).indication(interactions, LocalIndication.current))
        HeadingRow(title, state, stateLines, moving)
    }
}

/**
 * Lets what follows be [width] wide, if that is more. For the ripple: when its surface changes size, as the heading does on
 * the way, it goes on from the middle of the new one. This way it stays, and the heading only shows more of it. Both have the
 * same left edge in every language, as that is where a tap is measured from.
 */
private fun Modifier.asWideAs(width: Dp): Modifier =
    layout { part, constraints ->
        // The least, as there is no most yet while the heading is asked how high it would like to be.
        val height = constraints.minHeight
        val placed = part.measure(Constraints.fixed(maxOf(constraints.minWidth, width.roundToPx()), height))
        layout(constraints.minWidth, height) { placed.place(0, 0) }
    }

@Composable
private fun HeadingRow(
    title: String,
    state: String,
    stateLines: Int,
    moving: OpenCard?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(ARROW)) {
            val tint = MaterialTheme.colorScheme.onSurfaceVariant
            Icon(
                painter = painterResource(R.drawable.ic_next),
                contentDescription = null,
                modifier = Modifier.graphicsLayer { alpha = 1 - (moving?.progress ?: 0f) },
                tint = tint,
            )
            if (moving != null) {
                Icon(
                    painter = painterResource(R.drawable.ic_back),
                    contentDescription = null,
                    modifier = Modifier.graphicsLayer { alpha = moving.progress },
                    tint = tint,
                )
            }
        }
        Column(modifier = Modifier.padding(vertical = HEADING_TOP)) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(
                text = state,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                overflow = TextOverflow.Ellipsis,
                maxLines = stateLines,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * Brings the focus of a screen reader or a keyboard to the heading when the card opens or closes, as what had it can be gone.
 * It is the same element in the list and on the open card. Who touches the screen without them has no focus to keep.
 */
@Composable
private fun KeepFocus(
    isOpen: Boolean,
    focus: FocusRequester,
) {
    val view = LocalView.current
    val inputMode = LocalInputModeManager.current
    val screenReader = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var wasOpen by remember { mutableStateOf(isOpen) }
    LaunchedEffect(isOpen) {
        if (isOpen == wasOpen) return@LaunchedEffect
        wasOpen = isOpen
        val isTouched = inputMode.inputMode == InputMode.Touch
        if (isTouched && screenReader?.isTouchExplorationEnabled != true) return@LaunchedEffect
        // In touch mode nothing can have the focus. This leaves it, as an accessibility service's own action does.
        if (isTouched) view.requestFocusFromTouch()
        focus.requestFocus()
    }
}

/** Something the user should know, with a sign that does not depend on its color. */
@Composable
fun Notice(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val PADDING = 16.dp
private val GAP = 12.dp
private val ARROW = 24.dp

/** Of `shapes.extraLarge`, which cannot be told in numbers. */
private val CORNER = 28.dp

/** Above and below everything in a card. */
private val CARD_TOP = 4.dp

/** With one line for the title and one for the state, this makes the 56 dp of a heading. */
private val HEADING_TOP = 6.dp
private val HELP_GAP = 6.dp

/** The controls come into a card that is already large enough to show what they are. */
private const val CONTROLS_FROM = 0.35f
