package org.iloni.audio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.diagnostics.AppInfo

/** What every destination has: its title, and the badge of Audio Dev. Controls belong further down, by the thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DestinationScaffold(
    destination: Destination,
    isDev: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(destination.label), modifier = Modifier.semantics { heading() }) },
                actions = { if (isDev) DevBadge(Modifier.padding(end = 12.dp)) },
            )
        },
        content = content,
    )
}

/** Says that a destination has nothing in it yet. Its real screen replaces this one. */
@Composable
fun PlaceholderScreen(
    destination: Destination,
    appInfo: AppInfo,
    modifier: Modifier = Modifier,
) {
    val text =
        when (destination) {
            Destination.Tune -> R.string.tune_placeholder
            Destination.Profiles -> R.string.profiles_placeholder
            Destination.Settings -> R.string.settings_placeholder
        }
    DestinationScaffold(destination, appInfo.isDev, modifier) { insets ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(insets)
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
            if (destination == Destination.Settings) {
                Text(
                    text = stringResource(R.string.version, appInfo.versionName, appInfo.versionCode),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
