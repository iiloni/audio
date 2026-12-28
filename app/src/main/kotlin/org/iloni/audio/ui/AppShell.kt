package org.iloni.audio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuite
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldLayout
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.iloni.audio.ui.profiles.ProfilePill
import org.iloni.audio.ui.profiles.ProfileRailPill
import org.iloni.audio.ui.profiles.ProfileSwitcherState

/** From this width on, the navigation is a rail (docs/spec.md, 5.1). */
private val RAIL_FROM = 600.dp

/** Below this height, the rail starts right at the top, so that everything fits a phone on its side. */
private val SHORT_BELOW = 480.dp

/**
 * The navigation and the profile pill around a destination: the pill above a bottom bar on compact windows, and at
 * the foot of a rail from [RAIL_FROM] on. [content] is the same composition in both, so it keeps its state.
 */
@Composable
fun AppShell(
    destination: Destination,
    onDestinationChange: (Destination) -> Unit,
    switcher: ProfileSwitcherState,
    onOpenSwitcher: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val hasRail = LocalWindowInfo.current.containerDpSize.width >= RAIL_FROM
    val type =
        if (hasRail) NavigationSuiteType.WideNavigationRailCollapsed else NavigationSuiteType.ShortNavigationBarCompact
    val items = @Composable { DestinationItems(destination, onDestinationChange, type) }
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.background) {
        NavigationSuiteScaffoldLayout(
            navigationSuite = {
                if (hasRail) {
                    Rail(items) { ProfileRailPill(switcher, onOpenSwitcher, it) }
                } else {
                    BottomDock(items) { ProfilePill(switcher, onOpenSwitcher, it) }
                }
            },
            navigationSuiteType = type,
        ) {
            // What the navigation covers of the system bars is no longer the content's to avoid.
            Box(Modifier.consumeWindowInsets(navigationInsets(hasRail))) { content() }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun navigationInsets(hasRail: Boolean): WindowInsets =
    if (hasRail) {
        WideNavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
    } else {
        ShortNavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom)
    }

@Composable
private fun DestinationItems(
    current: Destination,
    onChange: (Destination) -> Unit,
    type: NavigationSuiteType,
) {
    Destination.entries.forEach { destination ->
        NavigationSuiteItem(
            selected = destination == current,
            onClick = { onChange(destination) },
            icon = { Icon(painterResource(destination.icon), contentDescription = null) },
            label = { Text(stringResource(destination.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationSuiteType = type,
        )
    }
}

/** One surface for the pill and the bar below it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BottomDock(
    items: @Composable () -> Unit,
    pill: @Composable (Modifier) -> Unit,
) {
    Surface(color = ShortNavigationBarDefaults.containerColor) {
        Column {
            pill(
                Modifier
                    .windowInsetsPadding(ShortNavigationBarDefaults.windowInsets.only(WindowInsetsSides.Horizontal))
                    .padding(start = 12.dp, top = 12.dp, end = 12.dp)
                    .fillMaxWidth(),
            )
            NavigationSuite(NavigationSuiteType.ShortNavigationBarCompact, content = items)
        }
    }
}

/**
 * Material's collapsed rail, with a foot for the pill, which Material's own has no place for. The destinations
 * scroll if large text leaves too little height for them, and the pill always stays in place.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Rail(
    items: @Composable () -> Unit,
    pill: @Composable (Modifier) -> Unit,
) {
    val isShort = LocalWindowInfo.current.containerDpSize.height < SHORT_BELOW
    // Material's 96 dp, and more where large text would not fit it.
    val width = (72.dp * LocalDensity.current.fontScale).coerceIn(96.dp, 144.dp)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier =
                Modifier
                    .windowInsetsPadding(WideNavigationRailDefaults.windowInsets)
                    .width(width)
                    .fillMaxHeight(),
        ) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = if (isShort) 8.dp else 44.dp, bottom = 8.dp)
                        .selectableGroup()
                        .semantics { isTraversalGroup = true },
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items()
            }
            pill(Modifier.padding(start = 4.dp, end = 4.dp, bottom = if (isShort) 8.dp else 16.dp).fillMaxWidth())
        }
    }
}
