package org.iloni.audio.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import org.iloni.audio.R

/**
 * What every destination has. Its name is only in the navigation and for screen readers, as a title would cost height. A
 * [notice] is what the user should see before anything else there.
 *
 * What scrolls in [content] takes up the whole height and ends with the padding that it is given ([ScrollingColumn]), as the
 * status bar and the app's toolbar lie over it.
 */
@Composable
fun DestinationScaffold(
    destination: Destination,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) = PageScaffold(title = stringResource(destination.label), modifier = modifier, notice = notice, content = content)

/** A destination, or with [onBack] a page inside one, which has a title bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    notice: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val toolbar = LocalToolbarSpace.current
    val background = MaterialTheme.colorScheme.background
    val statusBar = ScaffoldDefaults.contentWindowInsets.asPaddingValues().calculateTopPadding()
    Box(modifier.semantics { paneTitle = title }) {
        Scaffold(
            topBar = {
                Column {
                    if (onBack != null) TitleBar(title, onBack)
                    if (notice != null) NoticeSlot(top = if (onBack == null) statusBar else 0.dp, notice)
                }
            },
            bottomBar = {
                if (bottomBar != null) {
                    // Above the toolbar. Nothing scrolls behind either of them then.
                    val covered = PaddingValues(bottom = toolbar)
                    Box(Modifier.background(background).padding(covered).consumeWindowInsets(covered)) { bottomBar() }
                }
            },
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets(bottom = toolbar)),
        ) { insets ->
            val direction = LocalLayoutDirection.current
            content(
                PaddingValues(
                    start = insets.calculateStartPadding(direction),
                    // The bar at the top has no height while it has nothing to say.
                    top = maxOf(insets.calculateTopPadding(), statusBar),
                    end = insets.calculateEndPadding(direction),
                    bottom = insets.calculateBottomPadding(),
                ),
            )
        }
        if (onBack == null) StatusBarProtection(statusBar)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TitleBar(
    title: String,
    onBack: () -> Unit,
) = TopAppBar(
    title = {
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    },
    navigationIcon = {
        IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
    },
)

/** Takes no room while [notice] is empty. */
@Composable
private fun NoticeSlot(
    top: Dp,
    notice: @Composable () -> Unit,
) {
    // With large text or in a low window it scrolls, rather than cover what it is about.
    val highest = LocalWindowInfo.current.containerDpSize.height * NOTICE_SHARE
    Layout(
        content = notice,
        modifier =
            Modifier
                .windowInsetsPadding(ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal))
                .heightIn(max = highest + top)
                .verticalScroll(rememberScrollState()),
    ) { parts, constraints ->
        if (parts.isEmpty()) return@Layout layout(constraints.maxWidth, 0) {}
        val side = 16.dp.roundToPx()
        val above = (top + 8.dp).roundToPx()
        val placed = parts.map { it.measure(constraints.offset(horizontal = -2 * side).copy(minHeight = 0)) }
        layout(constraints.maxWidth, above + placed.sumOf { it.height } + 8.dp.roundToPx()) {
            var y = above
            placed.forEach {
                it.placeRelative(side, y)
                y += it.height
            }
        }
    }
}

/** Keeps the status bar readable over what scrolls under it. */
@Composable
private fun StatusBarProtection(height: Dp) {
    val color = MaterialTheme.colorScheme.background
    val fade = Brush.verticalGradient(0f to color, 0.7f to color.copy(alpha = 0.85f), 1f to color.copy(alpha = 0f))
    Spacer(Modifier.fillMaxWidth().height(height * 1.2f).background(fade))
}

/** Scrolls under the bars that take [insets] and ends clear of them. */
@Composable
fun ScrollingColumn(
    insets: PaddingValues,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) = BringIntoViewClearOf(insets.calculateTopPadding(), insets.calculateBottomPadding()) {
    Column(
        modifier =
            modifier
                .verticalScroll(scroll)
                .padding(insets)
                .consumeWindowInsets(insets)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        content = content,
    )
}

/** What is brought into view in [content], as by the keyboard's focus, does not end up below a bar at the [top] or [bottom]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BringIntoViewClearOf(
    top: Dp,
    bottom: Dp,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val spec = remember(top, bottom, density) { with(density) { ClearOfBars(top.toPx(), bottom.toPx()) } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
internal class ClearOfBars(
    private val top: Float,
    private val bottom: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = super.calculateScrollDistance(offset - top, size, (containerSize - top - bottom).coerceAtLeast(0f))
}

private const val NOTICE_SHARE = 0.4f
