package org.iloni.swell.ui.tune

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import org.iloni.swell.ui.BringIntoViewClearOf
import kotlin.math.roundToInt

/** Where the graph and the cards are (docs/spec.md, 5.1). */
internal data class TuneArrangement(
    val isSideBySide: Boolean,
    /** Whether the graph stays in place while the cards scroll. Otherwise it scrolls with them. */
    val graphStays: Boolean,
    /** Null for all the height there is. */
    val graphHeight: Dp?,
    val columns: Int = 1,
    /** Whether the switch of what a finger drags is below the graph. */
    val hasModeSwitch: Boolean = true,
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
 * Where the graph is while a card is open. That is where it was, unless it scrolls with the cards: in so low a window it makes
 * room for the card beside it, or below it if the window is also narrow. [height] is as in [arrangementOf].
 */
internal fun TuneArrangement.withOpenCard(
    windowWidth: Dp,
    height: Dp,
): TuneArrangement =
    when {
        graphStays -> {
            this
        }

        canChooseLayout(windowWidth) -> {
            TuneArrangement(isSideBySide = true, graphStays = true, graphHeight = null)
        }

        else -> {
            TuneArrangement(
                isSideBySide = false,
                graphStays = true,
                graphHeight = (height * LOW_GRAPH_SHARE).coerceIn(LOWEST_GRAPH_WITH_CARD, LOWEST_GRAPH),
                hasModeSwitch = false,
            )
        }
    }

/**
 * The first card of each column, by the number of columns. They are read one column after the other, in the order that they
 * have in one column.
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
 * on when the user or the window changes the arrangement: a drag, an open card, and TalkBack's focus.
 *
 * The same goes for [openCard], which grows from its place in the list to the whole settings area and back. The list keeps its
 * own arrangement meanwhile, and how far it is scrolled, so that the card always has a place to go back to.
 *
 * @param insets what bars lie over. The cards scroll under them.
 * @param systemBottom what the system bar alone lies over at the bottom, as the toolbar is away while a card is open
 * @param header above the cards, over all columns, and above an open card
 * @param cards one layout node for each of [Module], or nothing
 */
@Composable
internal fun TuneLayout(
    isGraphWide: Boolean,
    insets: PaddingValues,
    systemBottom: Dp,
    openCard: OpenCard,
    graph: @Composable (TuneArrangement) -> Unit,
    header: @Composable () -> Unit,
    cards: @Composable (OpenArea) -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val direction = LocalLayoutDirection.current
    val start = insets.calculateStartPadding(direction)
    val end = insets.calculateEndPadding(direction)
    val top = insets.calculateTopPadding() + TOP_GAP
    val bottom = insets.calculateBottomPadding() + MARGIN
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val height = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding()
    val arrangement =
        arrangementOf(
            windowWidth = windowWidth,
            width = maxWidth - start - end,
            height = height,
            fontScale = LocalDensity.current.fontScale,
            isGraphWide = isGraphWide,
        )
    val withCard = arrangement.withOpenCard(windowWidth, height)
    // The graph moves only where it would otherwise scroll with the cards.
    val movesGraph = withCard != arrangement
    // Read here for all that is laid out below, and not while that happens: after its last frame on the way back, the card would
    // be measured as one in the list while it still has its controls, as it is only composed anew later.
    val open = openCard.module
    val isOpen = open != null
    // On a compact window, an open card goes on to its edges.
    val isToEdge = !canChooseLayout(windowWidth)
    val content = (maxWidth - start - end - MARGIN * 2).coerceAtLeast(0.dp)
    val area =
        OpenArea(
            width =
                when {
                    withCard.isSideBySide -> cardsWidthOf(content)
                    isToEdge -> content + MARGIN * 2
                    else -> content
                },
            toEdge = systemBottom.takeIf { isToEdge },
        ).let { it.copy(widest = maxOf(it.width, content / arrangement.columns)) }
    val openBottom = if (isToEdge) 0.dp else systemBottom + MARGIN

    val cardScroll = rememberScrollState()
    val pageScroll = rememberScrollState()
    val places = remember { CardPlaces(cardScroll, pageScroll) }
    // Before the new arrangement is measured, while the places are still those of the old one.
    places.keepFor(arrangement)
    val viewport = constraints.maxHeight
    // Where the cards begin at the top of the window, and not below a graph that stays.
    val underTop = if (arrangement.isSideBySide) top else 0.dp

    BringIntoViewClearOf(top = if (arrangement.graphStays) underTop else top, bottom = bottom) {
        StayPut(isOpen) {
            Layout(
                content = {
                    Box(Modifier.semantics { isTraversalGroup = true }, propagateMinConstraints = true) {
                        // Its height is set below while it moves.
                        graph(if (movesGraph && isOpen) withCard.copy(graphHeight = null) else arrangement)
                    }
                    val scrolls = Modifier.verticalScroll(cardScroll, enabled = !isOpen)
                    Box(
                        modifier =
                            Modifier
                                .semantics { isTraversalGroup = true }
                                .then(if (arrangement.graphStays) scrolls else Modifier),
                        propagateMinConstraints = true,
                    ) {
                        CardColumns(
                            columns = arrangement.columns,
                            places = places,
                            open = open,
                            openCard = openCard,
                            top = underTop,
                            bottom = bottom,
                            header = header,
                            cards = { cards(area) },
                        )
                    }
                },
                // Always there, as a drag in the graph would end if something around it that takes touches went away.
                modifier = Modifier.verticalScroll(pageScroll, enabled = !arrangement.graphStays && !isOpen),
            ) { (graphPart, cardsPart), outer ->
                val margin = MARGIN.roundToPx()
                val gap = GRAPH_GAP.roundToPx()
                val left = start.roundToPx() + margin
                val right = end.roundToPx() + margin
                val graphTop = top.roundToPx()
                val across = (outer.maxWidth - left - right).coerceAtLeast(0)
                val cardsWidth = cardsWidthOf(content).roundToPx().coerceAtMost(across)
                val besideCards = (across - cardsWidth - margin).coerceAtLeast(0)
                val openEnd = viewport - openBottom.roundToPx()
                if (arrangement.isSideBySide) {
                    val graphHeight = (viewport - graphTop - bottom.roundToPx()).coerceAtLeast(0)
                    val graphPlaced = graphPart.measure(Constraints.fixed(besideCards, graphHeight))
                    places.openArea = IntRect(0, graphTop, cardsWidth, maxOf(openEnd, graphTop))
                    places.usable = graphHeight
                    val cardsPlaced = cardsPart.measure(Constraints.fixed(cardsWidth, viewport))
                    layout(outer.maxWidth, viewport) {
                        places.cardsTop = 0
                        graphPlaced.placeRelative(left, graphTop)
                        cardsPlaced.placeRelative(outer.maxWidth - right - cardsWidth, 0)
                    }
                } else {
                    val stays = arrangement.graphStays
                    val bleed = if (isToEdge) margin else 0
                    val opened =
                        if (withCard.isSideBySide) {
                            IntSize(besideCards, (openEnd - graphTop).coerceAtLeast(0))
                        } else {
                            IntSize(across, (withCard.graphHeight ?: 0.dp).roundToPx())
                        }
                    val graphPlaced =
                        if (movesGraph && isOpen) {
                            val inList = places.graphHeight ?: (arrangement.graphHeight ?: 0.dp).roundToPx()
                            val size = lerp(IntSize(across, inList), opened, openCard.progress)
                            graphPart.measure(Constraints.fixed(size.width, size.height))
                        } else {
                            graphPart.measure(Constraints.fixedWidth(across)).also { places.graphHeight = it.height }
                        }
                    val cardsTop = graphTop + (places.graphHeight ?: graphPlaced.height) + gap
                    places.openArea =
                        when {
                            stays -> {
                                IntRect(-bleed, 0, across + bleed, maxOf(openEnd - cardsTop, 0))
                            }

                            withCard.isSideBySide -> {
                                val x = besideCards + margin
                                IntRect(x, graphTop, x + cardsWidth, maxOf(openEnd, graphTop)).translate(0, -cardsTop)
                            }

                            else -> {
                                val y = graphTop + opened.height + gap
                                IntRect(-bleed, y, across + bleed, maxOf(openEnd, y)).translate(0, -cardsTop)
                            }
                        }
                    places.usable = viewport - bottom.roundToPx() - if (stays) cardsTop else graphTop
                    val cardsPlaced =
                        cardsPart.measure(
                            if (stays) {
                                Constraints.fixed(across, (viewport - cardsTop).coerceAtLeast(0))
                            } else {
                                Constraints.fixedWidth(across)
                            },
                        )
                    layout(outer.maxWidth, if (stays) viewport else maxOf(viewport, cardsTop + cardsPlaced.height)) {
                        places.cardsTop = if (stays) 0 else cardsTop - graphTop
                        // It stays in the window while the page around it is scrolled as the list was.
                        val scrolled = if (movesGraph && isOpen) pageScroll.value * openCard.progress else 0f
                        graphPlaced.placeRelative(left, graphTop + scrolled.roundToInt())
                        cardsPlaced.placeRelative(left, cardsTop)
                    }
                }
            }
        }
    }
}

private fun lerp(
    start: IntSize,
    stop: IntSize,
    fraction: Float,
) = IntSize(lerp(start.width, stop.width, fraction), lerp(start.height, stop.height, fraction))

/** Beside the graph, in a window that has room for [content] between its margins. */
private fun cardsWidthOf(content: Dp): Dp = minOf((content + MARGIN * 2) / 2, WIDEST_CARDS, content)

/** While a card is open, the list behind it does not scroll for what is brought into view on the card. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StayPut(
    isOpen: Boolean,
    content: @Composable () -> Unit,
) {
    val spec = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides if (isOpen) NoScroll else spec, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
private object NoScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ) = 0f
}

/**
 * With [top] and [bottom] free inside of what scrolls. The list is laid out as if no card were open.
 *
 * @param open the card that [openCard] was for when [cards] were composed
 */
@Composable
private fun CardColumns(
    columns: Int,
    places: CardPlaces,
    open: Module?,
    openCard: OpenCard,
    top: Dp,
    bottom: Dp,
    header: @Composable () -> Unit,
    cards: @Composable () -> Unit,
) = Layout(
    contents = listOf(header, cards),
    modifier = Modifier.onGloballyPositioned { places.restore(open) },
) { (headerParts, cardParts), constraints ->
    val gap = CARD_GAP.roundToPx()
    val first = top.roundToPx()
    val width = constraints.maxWidth
    val cardWidth = ((width - gap * (columns - 1)) / columns).coerceAtLeast(0)
    val openIndex = open?.ordinal?.takeIf { it in cardParts.indices }
    val progress = if (openIndex == null) 0f else openCard.progress

    val area = places.openArea
    // An area that goes on to the edges of the window is that much wider on either side.
    val margin = maxOf(-area.left, 0)
    val headerWidth = lerp(width, area.width - 2 * margin, progress).coerceAtLeast(0)
    val headerPlaced = headerParts.map { it.measure(Constraints.fixedWidth(headerWidth)) }
    val headerHeight = headerPlaced.sumOf { it.height + gap }

    val inList = IntArray(cardParts.size)
    val cardsPlaced =
        cardParts.mapIndexed { i, card ->
            if (i == openIndex) {
                inList[i] = card.maxIntrinsicHeight(cardWidth)
                openCard.size = IntSize(area.width, (area.height - headerHeight).coerceAtLeast(inList[i]))
                val size = lerp(IntSize(cardWidth, inList[i]), openCard.size, progress)
                card.measure(Constraints.fixed(size.width, size.height))
            } else {
                card.measure(Constraints.fixedWidth(cardWidth)).also { inList[i] = it.height }
            }
        }
    val ends = IntArray(columns) { headerHeight }
    val tops =
        cardsPlaced.indices.map { i ->
            val column = columnOf(Module.entries[i], columns)
            ends[column].also { ends[column] += inList[i] + gap }
        }
    val height = first + ends.max() - gap + bottom.roundToPx()
    layout(width, constraints.constrainHeight(height)) {
        places.tops = tops
        places.heights = inList.toList()
        // Where the area begins in what is scrolled.
        val areaTop = if (openIndex == null) 0 else places.scrolled + area.top
        var y = lerp(first, areaTop, progress)
        headerPlaced.forEach {
            it.placeRelative(lerp(0, area.left + margin, progress), y)
            y += it.height + gap
        }
        val others = 1 - progress / OTHERS_GONE_AT
        cardsPlaced.forEachIndexed { i, card ->
            val x = columnOf(Module.entries[i], columns) * (cardWidth + gap)
            when {
                i == openIndex -> {
                    card.placeRelative(
                        x = lerp(x, area.left, progress),
                        y = lerp(first + tops[i], areaTop + headerHeight, progress),
                        zIndex = 1f,
                    )
                }

                openIndex == null -> {
                    card.placeRelative(x, first + tops[i])
                }

                // What is not placed can neither be touched nor found by a screen reader.
                others > 0 -> {
                    card.placeRelativeWithLayer(x, first + tops[i]) { alpha = others }
                }
            }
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
    /** From where the cards begin. Of the last layout, like all that follows. */
    var tops: List<Int> = emptyList()
    var heights: List<Int> = emptyList()

    /** How far to scroll for the cards to begin where the screen does, below what covers its top. */
    var cardsTop = 0

    /** How much of the height for the cards no bar covers. */
    var usable = 0

    /** Of the graph while no card is open, with what is below it. Null before that was so. */
    var graphHeight: Int? = null

    /** What an open card and the header have, from where the cards' part is while nothing is scrolled. */
    var openArea by mutableStateOf(IntRect.Zero)

    private var arrangement: TuneArrangement? = null
    private var kept: Place? = null

    /** What was kept last, and how far that scrolled. It holds until the user scrolls, so that switching back loses nothing. */
    private var restored: Pair<Place, Int>? = null

    private val scroll get() = if (arrangement?.graphStays == true) cardScroll else pageScroll

    val scrolled get() = scroll.value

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

    /** After the layout and before it is drawn, so that nothing is seen to move. The list has a place for [open] in view. */
    fun restore(open: Module?) {
        restoreKept()
        val card = open?.ordinal?.takeIf { it in tops.indices } ?: return
        val y = cardsTop + tops[card] - scroll.value
        val height = heights[card]
        when {
            y + height <= 0 -> scrollBy(y)
            y >= usable -> scrollBy(y + height - usable)
        }
    }

    private fun scrollBy(distance: Int) {
        scroll.dispatchRawDelta(distance.toFloat())
        restored = restored?.copy(second = scroll.value)
    }

    private fun restoreKept() {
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
private val GRAPH_STAYS_FROM = 480.dp

/** With an open card below it in a window that is low and narrow, where every control counts. */
private val LOWEST_GRAPH_WITH_CARD = 96.dp
private const val LOW_GRAPH_SHARE = 0.35f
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

/** The other cards are gone after this much of the way, before the open one is over them. */
private const val OTHERS_GONE_AT = 0.4f
