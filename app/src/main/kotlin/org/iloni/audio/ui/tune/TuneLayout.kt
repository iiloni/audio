package org.iloni.audio.ui.tune

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp

/** Where the graph and the cards are (docs/spec.md, 5.1). */
internal data class TuneArrangement(
    val isSideBySide: Boolean,
    /** Whether the graph stays in place while the cards scroll. Otherwise it scrolls with them. */
    val graphStays: Boolean,
    /** Null for all the height there is. */
    val graphHeight: Dp?,
    val columns: Int = 1,
    /** Whether what is below the graph fits beside each other, which leaves more height for the cards. */
    val hasControlsInOneRow: Boolean = false,
)

/** Whether the window is wide enough for the user to choose where the cards are. */
internal fun canChooseLayout(windowWidth: Dp): Boolean = windowWidth >= CHOICE_FROM

/** @param width and [height] are what the screen has, without the navigation */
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
            graphHeight = LOWEST_GRAPH,
        )
    }
    if (!isGraphWide) return TuneArrangement(isSideBySide = true, graphStays = true, graphHeight = null)
    val largerText = (fontScale - 1).coerceAtLeast(0f)
    val content = width - MARGIN * 2
    val narrowestCard = NARROWEST_CARD * (1 + largerText / 2)
    return TuneArrangement(
        isSideBySide = false,
        // The text below the graph grows with the font, and takes its height from the cards.
        graphStays = height >= GRAPH_STAYS_FROM + HEIGHT_FOR_DOUBLE_TEXT * largerText,
        graphHeight = (height * GRAPH_SHARE).coerceIn(LOWEST_GRAPH, HIGHEST_WIDE_GRAPH),
        columns = ((content + CARD_GAP) / (narrowestCard + CARD_GAP)).toInt().coerceIn(1, COLUMN_STARTS.size),
        hasControlsInOneRow = content >= ONE_ROW_FROM * fontScale,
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
 * @param header above the cards, over all columns
 * @param cards one layout node for each of [Module], or nothing
 */
@Composable
internal fun TuneLayout(
    isGraphWide: Boolean,
    graph: @Composable (TuneArrangement) -> Unit,
    header: @Composable () -> Unit,
    cards: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val arrangement =
        arrangementOf(
            windowWidth = LocalWindowInfo.current.containerDpSize.width,
            width = maxWidth,
            height = maxHeight,
            fontScale = LocalDensity.current.fontScale,
            isGraphWide = isGraphWide,
        )
    val cardScroll = rememberScrollState()
    val pageScroll = rememberScrollState()
    val places = remember { CardPlaces(cardScroll, pageScroll) }
    // Before the new arrangement is measured, while the places are still those of the old one.
    places.keepFor(arrangement)
    val viewport = constraints.maxHeight

    Layout(
        content = {
            Box(Modifier.semantics { isTraversalGroup = true }, propagateMinConstraints = true) { graph(arrangement) }
            Box(
                modifier =
                    Modifier
                        .semantics { isTraversalGroup = true }
                        .then(if (arrangement.graphStays) Modifier.verticalScroll(cardScroll) else Modifier),
            ) {
                CardColumns(arrangement.columns, places, header, cards)
            }
        },
        // Always there, as a drag in the graph would end if something around it that takes touches went away.
        modifier = Modifier.verticalScroll(pageScroll, enabled = !arrangement.graphStays),
    ) { (graphPart, cardsPart), outer ->
        val margin = MARGIN.roundToPx()
        val content = (outer.maxWidth - 2 * margin).coerceAtLeast(0)
        if (arrangement.isSideBySide) {
            val cardsWidth = minOf(outer.maxWidth / 2, WIDEST_CARDS.roundToPx(), content)
            val graphWidth = (content - cardsWidth - margin).coerceAtLeast(0)
            val graphPlaced =
                graphPart.measure(Constraints.fixed(graphWidth, (viewport - margin).coerceAtLeast(0)))
            val cardsPlaced = cardsPart.measure(Constraints.fixed(cardsWidth, viewport))
            layout(outer.maxWidth, viewport) {
                places.cardsTop = 0
                graphPlaced.placeRelative(margin, 0)
                cardsPlaced.placeRelative(outer.maxWidth - margin - cardsWidth, 0)
            }
        } else {
            val width = Constraints.fixedWidth(content)
            val graphPlaced = graphPart.measure(width)
            val cardsTop = graphPlaced.height + GRAPH_GAP.roundToPx()
            val stays = arrangement.graphStays
            val cardsPlaced =
                cardsPart.measure(
                    if (stays) Constraints.fixed(content, (viewport - cardsTop).coerceAtLeast(0)) else width,
                )
            layout(outer.maxWidth, if (stays) viewport else cardsTop + cardsPlaced.height) {
                places.cardsTop = if (stays) 0 else cardsTop
                graphPlaced.placeRelative(margin, 0)
                cardsPlaced.placeRelative(margin, cardsTop)
            }
        }
    }
}

@Composable
private fun CardColumns(
    columns: Int,
    places: CardPlaces,
    header: @Composable () -> Unit,
    cards: @Composable () -> Unit,
) = Layout(
    contents = listOf(header, cards),
    modifier = Modifier.onGloballyPositioned { places.restore() },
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
    // Below the last card is the margin of the screen in place of a gap.
    val height = ends.max() - gap + MARGIN.roundToPx()
    layout(width, constraints.constrainHeight(height)) {
        places.tops = tops
        places.heights = cardsPlaced.map { it.height }
        var y = 0
        headerPlaced.forEach {
            it.placeRelative(0, y)
            y += it.height + gap
        }
        cardsPlaced.forEachIndexed { i, card ->
            card.placeRelative(columnOf(Module.entries[i], columns) * (cardWidth + gap), tops[i])
        }
    }
}

/**
 * Keeps the first card that is in view there when the arrangement changes: how far the cards are scrolled means something else
 * in columns of another number or width.
 */
private class CardPlaces(
    private val cardScroll: ScrollState,
    private val pageScroll: ScrollState,
) {
    /** From the top of the cards. Of the last layout, like all that follows. */
    var tops: List<Int> = emptyList()
    var heights: List<Int> = emptyList()

    /** Where the cards begin in what scrolls. */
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

    /** @property card null for the top of what scrolls */
    private data class Place(
        val card: Int?,
        val offset: Int,
    )
}

private val CHOICE_FROM = 600.dp

/** With less height than this, a graph that stays would leave too little of the cards. It scrolls with them instead. */
private val GRAPH_STAYS_FROM = 520.dp
private val HEIGHT_FOR_DOUBLE_TEXT = 240.dp

private val LOWEST_GRAPH = 200.dp

/** Higher than this, a tablet held upright would only lose cards to it. */
private val HIGHEST_WIDE_GRAPH = 440.dp
private const val GRAPH_SHARE = 0.42f
private val ONE_ROW_FROM = 560.dp
private val WIDEST_CARDS = 480.dp
private val NARROWEST_CARD = 260.dp
private val MARGIN = 16.dp
private val GRAPH_GAP = 8.dp
private val CARD_GAP = 12.dp
