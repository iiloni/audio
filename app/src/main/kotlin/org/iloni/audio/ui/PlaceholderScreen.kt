package org.iloni.audio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.diagnostics.AppInfo

/** Shows which build this is until Audio has screens. */
@Composable
fun PlaceholderScreen(
    appInfo: AppInfo,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier) { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = appInfo.name, style = MaterialTheme.typography.displaySmall)
            Text(
                text = stringResource(R.string.version, appInfo.versionName, appInfo.versionCode),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (appInfo.isDev) DevBadge()
        }
    }
}
