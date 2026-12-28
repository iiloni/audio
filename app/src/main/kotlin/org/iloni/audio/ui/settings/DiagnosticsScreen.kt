package org.iloni.audio.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.ui.InfoRow
import org.iloni.audio.ui.PageScaffold
import org.iloni.audio.ui.RowGroup

/** What the app sees and does now, and the way to take that along without anything personal. */
@Composable
fun DiagnosticsScreen(
    sections: List<DiagnosticsSection>,
    onCopy: () -> Unit,
    onBack: () -> Unit,
    isDev: Boolean,
    modifier: Modifier = Modifier,
) = PageScaffold(
    title = stringResource(R.string.diagnostics),
    isDev = isDev,
    modifier = modifier,
    onBack = onBack,
    bottomBar = {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    // Nothing on compact windows, where the app's own bar is below this one.
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    ).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Button(onClick = onCopy) { Text(stringResource(R.string.copy_bundle)) }
            Text(
                text = stringResource(R.string.copy_bundle_text),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    },
) { insets ->
    SettingsColumn(insets) {
        sections.forEach { section ->
            RowGroup(title = section.title) {
                section.lines.forEach { line -> row { shapes -> InfoRow(line.label, shapes, text = line.value) } }
            }
        }
    }
}
