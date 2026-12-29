package org.iloni.audio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** From this width on, the navigation is a rail (docs/spec.md, 5.1). */
private val RAIL_FROM = 600.dp

/** Below this height, the rail starts right at the top, so that everything fits a phone on its side. */
private val SHORT_BELOW = 480.dp

@Composable
internal fun hasRail(): Boolean = LocalWindowInfo.current.containerDpSize.width >= RAIL_FROM

/**
 * How much the floating toolbar covers at the bottom, system bar included. [PageScaffold] keeps the end of a page clear of it.
 * As with window insets, what lies between the two has nothing to do with it.
 */
internal val LocalToolbarSpace = compositionLocalOf { 0.dp }

/**
 * The navigation, the [powerButton] and the [profileButton] around a destination: a floating toolbar on compact windows, which the
 * content scrolls behind, and a rail from [RAIL_FROM] on. [content] is the same composition in both, so it keeps its state.
 *
 * @param isToolbarAway whether something in the destination has taken over the toolbar's place. The content goes on as if it
 * were there, so that nothing else moves. A rail takes no height, and stays.
 */
@Composable
fun AppShell(
    destination: Destination,
    onDestinationChange: (Destination) -> Unit,
    powerButton: @Composable () -> Unit,
    profileButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    isToolbarAway: Boolean = false,
    content: @Composable () -> Unit,
) {
    val hasRail = hasRail()
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.background) {
        Row {
            if (hasRail) Rail(destination, onDestinationChange, powerButton, profileButton)
            Scaffold(
                modifier = Modifier.weight(1f),
                bottomBar = {
                    if (!hasRail) {
                        val away by animateFloatAsState(
                            if (isToolbarAway) 1f else 0f,
                            MaterialTheme.motionScheme.defaultSpatialSpec(),
                        )
                        SlidDown({ away }) {
                            FloatingNavigation(destination, onDestinationChange, powerButton, profileButton)
                        }
                    }
                },
                contentWindowInsets = WindowInsets(),
            ) { covered ->
                // What the rail covers of the system bars is no longer the content's to avoid.
                val rail = WideNavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
                val taken = if (hasRail) rail else WindowInsets()
                Box(Modifier.consumeWindowInsets(taken)) {
                    CompositionLocalProvider(
                        LocalToolbarSpace provides covered.calculateBottomPadding(),
                        content = content,
                    )
                }
            }
        }
    }
}

/**
 * Takes the same room wherever it is. Once it is all the way down it is not placed, so that it can neither be touched nor found
 * by a screen reader. That needs a layout: a modifier which does not place what it is on leaves that where it was.
 */
@Composable
private fun SlidDown(
    share: () -> Float,
    content: @Composable () -> Unit,
) = Layout(content) { (part), constraints ->
    val placed = part.measure(constraints)
    layout(placed.width, placed.height) {
        if (share() < 1f) placed.place(0, (placed.height * share()).roundToInt())
    }
}

/**
 * Material's floating toolbar with a button beside it. Its own composable lets TalkBack collapse it, and this one is the only
 * way to the other destinations. It only leaves for an open card in Tune, which has a way back. Touches beside it reach the
 * content.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingNavigation(
    current: Destination,
    onChange: (Destination) -> Unit,
    powerButton: @Composable () -> Unit,
    profileButton: @Composable () -> Unit,
) {
    val offset = FloatingToolbarDefaults.ScreenOffset
    // Labels that do not fit would only be cut off. TalkBack has the names in either case.
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val room = (LocalWindowInfo.current.containerDpSize.width - offset * 2 - BESIDE_ITEMS) / Destination.entries.size
    val hasLabels = LABEL_WIDTH * fontScale <= room
    val itemWidth = room.coerceIn(48.dp, if (hasLabels) ITEM_WIDTH * fontScale else ITEM_WIDTH)
    // Content that scrolls behind fades out, so that it does not compete with the toolbar.
    val background = MaterialTheme.colorScheme.background
    val fade = Brush.verticalGradient(listOf(background.copy(alpha = 0f), background.copy(alpha = 0.9f)))
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(fade)
                .windowInsetsPadding(
                    ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ).padding(start = offset, top = 8.dp, end = offset, bottom = offset),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.semantics { isTraversalGroup = true },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = FloatingToolbarDefaults.ContainerShape,
                // The cards behind it have the toolbar's usual color.
                color = MaterialTheme.colorScheme.surfaceBright,
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier =
                        Modifier
                            .heightIn(min = FloatingToolbarDefaults.ContainerSize)
                            .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                        Destination.entries.forEachIndexed { index, destination ->
                            NavigationItem(
                                destination = destination,
                                isSelected = destination == current,
                                onClick = { onChange(destination) },
                                hasLabel = hasLabels,
                                shape = if (index == 0) FirstItemShape else ItemShape,
                                modifier = Modifier.width(itemWidth),
                            )
                        }
                    }
                    powerButton()
                }
            }
            profileButton()
        }
    }
}

/** Like Material's, but the selected one's background is behind the label too, and its [shape] can fit its place. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NavigationItem(
    destination: Destination,
    isSelected: Boolean,
    onClick: () -> Unit,
    hasLabel: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val container by animateColorAsState(
        if (isSelected) colors.secondaryContainer else colors.secondaryContainer.copy(alpha = 0f),
        motion,
    )
    val content by animateColorAsState(
        if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        motion,
    )
    val name = stringResource(destination.label)
    Column(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(container)
                .selectable(selected = isSelected, role = Role.Tab, onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(destination.icon),
            contentDescription = name.takeUnless { hasLabel },
            tint = content,
        )
        if (hasLabel) {
            Text(
                text = name,
                color = content,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/**
 * Material's collapsed rail, with a foot for the two buttons, which Material's own has no place for. The destinations are in the
 * middle of its height, and scroll if large text leaves too little height for them, and the buttons always stay in place. A low window has them side by side.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Rail(
    current: Destination,
    onChange: (Destination) -> Unit,
    powerButton: @Composable () -> Unit,
    profileButton: @Composable () -> Unit,
) {
    val isShort = LocalWindowInfo.current.containerDpSize.height < SHORT_BELOW
    // Material's 96 dp, and more where large text would not fit it.
    val width = (72.dp * LocalDensity.current.fontScale).coerceIn(if (isShort) 124.dp else 96.dp, 144.dp)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier =
                Modifier
                    .windowInsetsPadding(WideNavigationRailDefaults.windowInsets)
                    .width(width)
                    .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp)
                        .selectableGroup()
                        .semantics { isTraversalGroup = true },
                verticalArrangement = remember(isShort) { CenteredAbove(if (isShort) 64.dp else 132.dp) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Destination.entries.forEach { destination ->
                    NavigationItem(
                        destination = destination,
                        isSelected = destination == current,
                        onClick = { onChange(destination) },
                        hasLabel = true,
                        shape = ItemShape,
                        modifier = Modifier.width(width - 16.dp).heightIn(min = 56.dp),
                    )
                }
            }
            FlowRow(
                modifier = Modifier.padding(bottom = if (isShort) 8.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                maxItemsInEachRow = if (isShort) 2 else 1,
            ) {
                powerButton()
                profileButton()
            }
        }
    }
}

/** Of a destination in the toolbar if there is room, for text of the usual size. */
private val ITEM_WIDTH = 72.dp

/** In the middle of the height that includes a [foot] below, or as close to it as there is room above that. */
private class CenteredAbove(
    private val foot: Dp,
) : Arrangement.Vertical {
    override val spacing = 4.dp

    override fun Density.arrange(
        totalSize: Int,
        sizes: IntArray,
        outPositions: IntArray,
    ) {
        val gap = spacing.roundToPx()
        val room = totalSize - sizes.sum() - gap * (sizes.size - 1)
        var y = ((room + foot.roundToPx()) / 2).coerceAtMost(room).coerceAtLeast(0)
        sizes.forEachIndexed { index, size ->
            outPositions[index] = y
            y += size + gap
        }
    }
}

private val ItemShape = RoundedCornerShape(12.dp)

/** Its start is as round as the toolbar's around it. */
private val FirstItemShape = RoundedCornerShape(24.dp, 12.dp, 12.dp, 24.dp)

/** What the longest label needs at least, for text of the usual size. */
private val LABEL_WIDTH = 54.dp

/** What the toolbar's ends, the two buttons and the gap before each take. */
private val BESIDE_ITEMS = 136.dp
