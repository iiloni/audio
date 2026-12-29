package org.iloni.audio.ui.tune

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.iloni.audio.ui.BringIntoViewClearOf
import kotlin.math.roundToInt

/** Where the graph and the cards are (docs/spec.md, 5.1). */
internal data class TuneArrangement(
    val isSideBySide: Boolean,
    /** Whether the graph stays in place while the cards scroll. Otherwise it scrolls with them. */
    val graphStays: Boolean,
    /** Null for all the height there is. */
    val graphHeight: Dp?,
    val columns: Int = 1,
)

/** Whether the window is wide enough for the user to choose where the cards are. */
internal fun canChooseLayout(windowWidth: Dp): Boolean = windowWidth >= CHOICE_FROM

/** @param width and [height] are what the screen has, without the navigation and the system bars */
internal fun arrangementOf(
    windowWidth: Dp,
    width: Dp,
    height: Dp,
    fontScale: Float,
    isGraphWide: Boolean,
): TuneArrangement {
    if (!canChooseLayout(windowWidth)) {
        return TuneArrangement(
            isSideBySide = false,
            graphStays = height >= GRAPH_STAYS_FROM,
            graphHeight = (height * COMPACT_GRAPH_SHARE).coerceIn(LOWEST_GRAPH, HIGHEST_COMPACT_GRAPH),
        )
    }
    if (!isGraphWide) return TuneArrangement(isSideBySide = true, graphStays = true, graphHeight = null)
    val largerText = (fontScale - 1).coerceAtLeast(0f)
    val content = width - MARGIN * 2
    val narrowestCard = NARROWEST_CARD * (1 + largerText / 2)
    return TuneArrangement(
        isSideBySide = false,
        // The switch below the graph and the cards' headings grow with the font.
        graphStays = height >= GRAPH_STAYS_FROM + HEIGHT_FOR_DOUBLE_TEXT * largerText,
        graphHeight = (height * GRAPH_SHARE).coerceIn(LOWEST_GRAPH, HIGHEST_WIDE_GRAPH),
        columns = ((content + CARD_GAP) / (narrowestCard + CARD_GAP)).toInt().coerceIn(1, COLUMN_STARTS.size),
    )
}

/**
 * The first card of each column, by the number of columns. They are read one column after the other, in the order that they
 * have in one column. Which card is in which column does not depend on what is open, so opening one only moves those below it.
 */
private val COLUMN_STARTS =
    listOf(
        listOf(Module.AutoEq),
        listOf(Module.AutoEq, Module.BandDynamics),
        listOf(Module.AutoEq, Module.BassTuner, Module.Limiter),
    )

internal fun columnOf(
    module: Module,
    columns: Int,
): Int = COLUMN_STARTS[columns - 1].indexOfLast { it <= module }

/**
 * Lays out [graph] and the cards. All arrangements are one composition whose parts only move, so whatever goes on in them goes
 * on when the user or the window changes the arrangement: a drag, what is unfolded in a card, and TalkBack's focus.
 *
 * @param insets what bars lie over. The cards scroll under them.
 * @param places where the cards are, which also scrolls to one that is opened
 * @param header above the cards, over all columns
 * @param cards one layout node for each of [Module], or nothing
 */
@Composable
internal fun TuneLayout(
    isGraphWide: Boolean,
    insets: PaddingValues,
    places: CardPlaces,
    graph: @Composable (TuneArrangement) -> Unit,
    header: @Composable () -> Unit,
    cards: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val direction = LocalLayoutDirection.current
    val start = insets.calculateStartPadding(direction)
    val end = insets.calculateEndPadding(direction)
    val top = insets.calculateTopPadding() + TOP_GAP
    val bottom = insets.calculateBottomPadding() + MARGIN
    val arrangement =
        arrangementOf(
            windowWidth = LocalWindowInfo.current.containerDpSize.width,
            width = maxWidth - start - end,
            height = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding(),
            fontScale = LocalDensity.current.fontScale,
            isGraphWide = isGraphWide,
        )
    // Before the new arrangement is measured, while the places are still those of the old one.
    places.keepFor(arrangement)
    val viewport = constraints.maxHeight
    // Where the cards begin at the top of the window, and not below a graph that stays.
    val underTop = if (arrangement.isSideBySide) top else 0.dp

    BringIntoViewClearOf(top = if (arrangement.graphStays) underTop else top, bottom = bottom) {
        Layout(
            content = {
                Box(Modifier.semantics { isTraversalGroup = true }, propagateMinConstraints = true) {
                    graph(arrangement)
                }
                Box(
                    modifier =
                        Modifier
                            .semantics { isTraversalGroup = true }
                            .then(if (arrangement.graphStays) Modifier.verticalScroll(places.cardScroll) else Modifier),
                ) {
                    CardColumns(arrangement.columns, places, underTop, bottom, header, cards)
                }
            },
            // Always there, as a drag in the graph would end if something around it that takes touches went away.
            modifier =
                Modifier
                    .onTouch(places::stay)
                    .verticalScroll(places.pageScroll, enabled = !arrangement.graphStays),
        ) { (graphPart, cardsPart), outer ->
            val margin = MARGIN.roundToPx()
            val left = start.roundToPx() + margin
            val right = end.roundToPx() + margin
            val graphTop = top.roundToPx()
            val content = (outer.maxWidth - left - right).coerceAtLeast(0)
            if (arrangement.isSideBySide) {
                val cardsWidth = minOf((content + 2 * margin) / 2, WIDEST_CARDS.roundToPx(), content)
                val graphWidth = (content - cardsWidth - margin).coerceAtLeast(0)
                val graphHeight = (viewport - graphTop - bottom.roundToPx()).coerceAtLeast(0)
                val graphPlaced = graphPart.measure(Constraints.fixed(graphWidth, graphHeight))
                val cardsPlaced = cardsPart.measure(Constraints.fixed(cardsWidth, viewport))
                layout(outer.maxWidth, viewport) {
                    places.cardsTop = 0
                    graphPlaced.placeRelative(left, graphTop)
                    cardsPlaced.placeRelative(outer.maxWidth - right - cardsWidth, 0)
                }
            } else {
                val width = Constraints.fixedWidth(content)
                val graphPlaced = graphPart.measure(width)
                val cardsTop = graphTop + graphPlaced.height + GRAPH_GAP.roundToPx()
                val stays = arrangement.graphStays
                val cardsPlaced =
                    cardsPart.measure(
                        if (stays) Constraints.fixed(content, (viewport - cardsTop).coerceAtLeast(0)) else width,
                    )
                layout(outer.maxWidth, if (stays) viewport else cardsTop + cardsPlaced.height) {
                    places.cardsTop = if (stays) 0 else cardsTop - graphTop
                    graphPlaced.placeRelative(left, graphTop)
                    cardsPlaced.placeRelative(left, cardsTop)
                }
            }
        }
    }
}

/** With [top] and [bottom] free inside of what scrolls. */
@Composable
private fun CardColumns(
    columns: Int,
    places: CardPlaces,
    top: Dp,
    bottom: Dp,
    header: @Composable () -> Unit,
    cards: @Composable () -> Unit,
) = Layout(
    contents = listOf(header, cards),
    modifier =
        Modifier.onGloballyPositioned {
            places.restore()
            places.follow()
        },
) { (headerParts, cardParts), constraints ->
    val gap = CARD_GAP.roundToPx()
    val width = constraints.maxWidth
    val cardWidth = ((width - gap * (columns - 1)) / columns).coerceAtLeast(0)
    val headerPlaced = headerParts.map { it.measure(Constraints.fixedWidth(width)) }
    val cardsPlaced = cardParts.map { it.measure(Constraints.fixedWidth(cardWidth)) }
    val headerHeight = headerPlaced.sumOf { it.height + gap }
    val ends = IntArray(columns) { headerHeight }
    val tops =
        cardsPlaced.mapIndexed { i, card ->
            val column = columnOf(Module.entries[i], columns)
            ends[column].also { ends[column] += card.height + gap }
        }
    val first = top.roundToPx()
    val height = first + ends.max() - gap + bottom.roundToPx()
    layout(width, constraints.constrainHeight(height)) {
        places.tops = tops
        places.heights = cardsPlaced.map { it.height }
        var y = first
        headerPlaced.forEach {
            it.placeRelative(0, y)
            y += it.height + gap
        }
        cardsPlaced.forEachIndexed { i, card ->
            card.placeRelative(columnOf(Module.entries[i], columns) * (cardWidth + gap), first + tops[i])
        }
    }
}

/** Tells of a finger that comes down anywhere in here, and leaves the touch to whatever is below it. */
private fun Modifier.onTouch(onDown: () -> Unit): Modifier =
    pointerInput(onDown) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.changedToDownIgnoreConsumed() }) onDown()
            }
        }
    }

@Composable
internal fun rememberCardPlaces(): CardPlaces {
    val cardScroll = rememberScrollState()
    val pageScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val motion = rememberUpdatedState(MaterialTheme.motionScheme.defaultSpatialSpec<Float>())
    return remember(cardScroll, pageScroll, scope) { CardPlaces(cardScroll, pageScroll, scope) { motion.value } }
}

/**
 * Scrolls a card that is opened to the top, and keeps the first card that is in view there when the arrangement changes: how far
 * the cards are scrolled means something else in columns of another number or width.
 */
internal class CardPlaces(
    val cardScroll: ScrollState,
    val pageScroll: ScrollState,
    private val scope: CoroutineScope,
    private val motion: () -> AnimationSpec<Float>,
) {
    /** From where the cards begin. Of the last layout, like all that follows. */
    var tops: List<Int> = emptyList()
    var heights: List<Int> = emptyList()

    /** How far to scroll for the cards to begin where the screen does, below what covers its top. */
    var cardsTop = 0

    private var arrangement: TuneArrangement? = null
    private var kept: Place? = null

    /** What was kept last, and how far that scrolled. It holds until the user scrolls, so that switching back loses nothing. */
    private var restored: Pair<Place, Int>? = null

    private val scroll get() = if (arrangement?.graphStays == true) cardScroll else pageScroll

    /** Does nothing while the arrangement stays the same. */
    fun keepFor(next: TuneArrangement) {
        val before = arrangement
        if (next == before) return
        stay()
        if (before != null && kept == null) {
            val scrolled = Snapshot.withoutReadObservation { scroll.value }
            val y = scrolled - cardsTop
            // The graph was in view, and would be gone if the page did not start with it.
            val losesGraph = before.graphStays && !next.graphStays
            val card = tops.indices.firstOrNull { tops[it] + heights[it] > y }
            kept =
                when {
                    losesGraph -> Place(null, 0)
                    restored?.second == scrolled -> restored?.first
                    y <= 0 || card == null -> Place(null, 0)
                    else -> Place(card, y - tops[card])
                }
        }
        arrangement = next
    }

    /** After the layout and before it is drawn, so that nothing is seen to move. */
    fun restore() {
        val place = kept ?: return
        val (card, offset) = place
        kept = null
        val target = if (card == null) 0 else cardsTop + tops[card] + offset.coerceIn(0, heights[card])
        scroll.dispatchRawDelta((target - scroll.value).toFloat())
        restored = place to scroll.value
    }

    private var movement: Job? = null

    /** The card that is on its way to the top, and how far below that it is. */
    private var moving: Module? = null
    private var remaining = 0f

    /**
     * Scrolls until [module] is at the top, or as far as the cards go. A touch ends that ([stay]).
     *
     * The distance is animated, and not the scroll position, as the card's place and the end of the cards both move while cards
     * grow. It does not hold the scroll state either, which would then take the next tap to stop it, and not to open a card.
     */
    fun bringToTop(module: Module) {
        stay()
        movement =
            scope.launch {
                // Whatever still scrolls, such as to a heading that a mouse has just focused. A finger's drag goes on instead.
                scroll.stopScroll()
                val top = tops.getOrNull(module.ordinal) ?: return@launch
                remaining = (cardsTop + top - scroll.value).toFloat()
                moving = module
                animate(remaining, 0f, animationSpec = motion()) { value, _ ->
                    remaining = value
                    follow()
                }
                awaitGrown()
                moving = null
            }
    }

    /** Ends the movement of [bringToTop] where it is. */
    fun stay() {
        moving = null
        movement?.cancel()
        movement = null
    }

    /** Called in each frame and after each layout, so that the card doesn't jump by what the others grew in that frame. */
    fun follow() {
        val top = tops.getOrNull((moving ?: return).ordinal)
        // Something else scrolls, such as a mouse wheel or the keyboard's focus.
        if (top == null || scroll.isScrollInProgress) return stay()
        val target = (cardsTop + top - remaining).roundToInt().coerceIn(0, scroll.maxValue)
        scroll.dispatchRawDelta((target - scroll.value).toFloat())
    }

    /** The last cards only get as far as they have grown, which can take longer than the way there. */
    private suspend fun awaitGrown() {
        var last = heights
        var still = 0
        while (still < FRAMES_UNTIL_GROWN) {
            withFrameNanos {}
            still = if (heights == last) still + 1 else 0
            last = heights
        }
    }

    /** @property card null for the top of what scrolls */
    private data class Place(
        val card: Int?,
        val offset: Int,
    )
}

private const val FRAMES_UNTIL_GROWN = 6

private val CHOICE_FROM = 600.dp

/** With less height than this, a graph that stays would leave too little of the cards. It scrolls with them instead. */
private val GRAPH_STAYS_FROM = 480.dp
private val HEIGHT_FOR_DOUBLE_TEXT = 200.dp

private val LOWEST_GRAPH = 200.dp
private val HIGHEST_COMPACT_GRAPH = 280.dp
private const val COMPACT_GRAPH_SHARE = 0.3f

/** Higher than this, a tablet held upright would only lose cards to it. */
private val HIGHEST_WIDE_GRAPH = 440.dp
private const val GRAPH_SHARE = 0.42f
private val WIDEST_CARDS = 480.dp
private val NARROWEST_CARD = 260.dp
private val MARGIN = 16.dp
private val TOP_GAP = 8.dp
private val GRAPH_GAP = 8.dp
private val CARD_GAP = 8.dp
