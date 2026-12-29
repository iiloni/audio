package org.iloni.swell.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScrollingColumnTest {
    @get:Rule
    val compose = createComposeRule()

    private val rows = List(20) { BringIntoViewRequester() }
    private lateinit var scope: CoroutineScope

    private fun boundsAfterAsking(row: Int) =
        compose
            .run {
                runOnIdle { scope.launch { rows[row].bringIntoView() } }
                onNodeWithText("Row $row")
            }.getUnclippedBoundsInRoot()

    @Test
    fun `what is brought into view, as by the keyboard, does not end up below a bar`() {
        compose.setContent {
            scope = rememberCoroutineScope()
            ScrollingColumn(PaddingValues(top = 40.dp, bottom = 90.dp), Modifier.height(400.dp)) {
                rows.forEachIndexed { i, row ->
                    Text("Row $i", Modifier.height(48.dp).bringIntoViewRequester(row))
                }
            }
        }

        // The status bar's 40 dp and the column's own 8.
        assertEquals("not moved", 48f, boundsAfterAsking(0).top.value, 1f)
        assertEquals("above the toolbar", 400f - 90f, boundsAfterAsking(12).bottom.value, 1f)
        assertEquals("below the status bar", 40f, boundsAfterAsking(3).top.value, 1f)
    }
}
