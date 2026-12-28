package org.iloni.audio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.iloni.audio.R

/**
 * What every destination has: its title. Controls belong further down, by the thumb, and [actions] beside the title are only for
 * what is seldom used. A [notice] is what the user should see before anything else there.
 */
@Composable
fun DestinationScaffold(
    destination: Destination,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) = PageScaffold(
    title = stringResource(destination.label),
    modifier = modifier,
    notice = notice,
    actions = actions,
    content = content,
)

/** A destination, or with [onBack] a page inside one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    notice: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            modifier = Modifier.semantics { heading() },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                            }
                        }
                    },
                    actions = actions,
                )
                if (notice != null) {
                    // With large text or in a low window it scrolls, rather than cover what it is about.
                    val height = LocalWindowInfo.current.containerDpSize.height * NOTICE_SHARE
                    Column(
                        modifier =
                            Modifier
                                .windowInsetsPadding(
                                    TopAppBarDefaults.windowInsets.only(WindowInsetsSides.Horizontal),
                                ).heightIn(max = height)
                                .verticalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    ) {
                        notice()
                    }
                }
            }
        },
        bottomBar = bottomBar,
        content = content,
    )
}

private const val NOTICE_SHARE = 0.4f
