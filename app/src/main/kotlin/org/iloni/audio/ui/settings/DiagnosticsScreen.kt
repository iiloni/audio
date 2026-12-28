package org.iloni.audio.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.iloni.audio.R
import org.iloni.audio.ui.ActionBar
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
        ActionBar(stringResource(R.string.copy_bundle), onCopy, text = stringResource(R.string.copy_bundle_text))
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
