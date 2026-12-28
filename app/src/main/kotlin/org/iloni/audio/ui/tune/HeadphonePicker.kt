package org.iloni.audio.ui.tune

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.iloni.audio.R
import org.iloni.audio.autoeq.AutoEqCatalog
import org.iloni.audio.autoeq.AutoEqEntry
import org.iloni.audio.autoeq.AutoEqFilter
import org.iloni.audio.autoeq.HeadphoneType

/** What the user searches for, and what the catalog has. */
@Immutable
data class HeadphoneSearch(
    val query: String = "",
    val type: HeadphoneType? = null,
    /** Null until the first search is done. */
    val results: List<AutoEqEntry>? = null,
)

/** Finds a headphone in the bundled catalog. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadphonePickerSheet(
    catalog: AutoEqCatalog,
    onPick: (AutoEqEntry) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<HeadphoneType?>(null) }
    // The last results stay until the next are there, so that the list does not flicker with every letter.
    var results by remember { mutableStateOf<List<AutoEqEntry>?>(null) }
    LaunchedEffect(query, type) {
        if (results != null) delay(TYPING_MS)
        results = catalog.search(query, AutoEqFilter(type = type), MOST_RESULTS)
    }
    ModalBottomSheet(onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState) {
        HeadphonePicker(
            search = HeadphoneSearch(query, type, results),
            onQueryChange = { query = it },
            onTypeChange = { type = it },
            onPick = { entry ->
                onPick(entry)
                scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismissRequest() }
            },
        )
    }
}

/** The sheet's content. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HeadphonePicker(
    search: HeadphoneSearch,
    onQueryChange: (String) -> Unit,
    onTypeChange: (HeadphoneType?) -> Unit,
    onPick: (AutoEqEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        // As high as it can be from the start: it would jump with every number of results.
        modifier = modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = search.query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.autoeq_search)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon = {
                if (search.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.autoeq_search_clear))
                    }
                }
            },
            singleLine = true,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HeadphoneType.entries.forEach { type ->
                val isChosen = type == search.type
                FilterChip(
                    selected = isChosen,
                    onClick = { onTypeChange(if (isChosen) null else type) },
                    label = { Text(stringResource(type.label)) },
                    leadingIcon =
                        if (isChosen) {
                            { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                        } else {
                            null
                        },
                )
            }
        }
        val results = search.results ?: return@Column
        // Another list for other results: the best are on top, and a list keeps its place by what was there before.
        key(results) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(results, key = { _, entry -> entry.id }) { index, entry ->
                    SegmentedListItem(
                        onClick = { onPick(entry) },
                        shapes = ListItemDefaults.segmentedShapes(index, results.size),
                        supportingContent = { Text(entry.origin()) },
                    ) {
                        Text(entry.name)
                    }
                }
                item {
                    val text =
                        when {
                            results.isEmpty() && search.query.isBlank() -> stringResource(R.string.autoeq_none_of_type)
                            results.isEmpty() -> stringResource(R.string.autoeq_none_found, search.query.trim())
                            results.size >= MOST_RESULTS -> stringResource(R.string.autoeq_more, results.size)
                            else -> null
                        }
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (text != null) Text(text, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = stringResource(R.string.autoeq_attribution),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

/** Who measured it and on what, which tells entries of the same headphone apart. */
@Composable
private fun AutoEqEntry.origin(): String =
    listOfNotNull(source, rig, stringResource(R.string.autoeq_recommended).takeIf { recommended }).joinToString(" · ")

@get:StringRes
private val HeadphoneType.label: Int
    get() =
        when (this) {
            HeadphoneType.OVER_EAR -> R.string.autoeq_over_ear
            HeadphoneType.IN_EAR -> R.string.autoeq_in_ear
            HeadphoneType.EARBUD -> R.string.autoeq_earbud
        }

private const val MOST_RESULTS = 100
private const val TYPING_MS = 120L
