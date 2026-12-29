package org.iloni.audio.ui.tune

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp

private fun does(what: String) =
    SemanticsMatcher("does: $what") { it.config.getOrNull(SemanticsActions.OnClick)?.label == what }

/** The heading of the card that has the settings area. */
internal val isOpenCard = does("return to the list")

internal val isCardHeading = does("open") or isOpenCard

/** Opens the card of [module] from the list, for which another one is closed first. The toolbar may cover it. */
internal fun ComposeTestRule.openCard(module: String) {
    closeCard()
    onNode(hasText(module) and isCardHeading).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}

/** Closes the open card with its arrow, if there is one. */
internal fun ComposeTestRule.closeCard() {
    waitForIdle()
    val open = onNode(isOpenCard)
    if (open.isDisplayed()) open.performArrowClick()
    waitForIdle()
}

/** Not in the middle of the heading, where the button for help can be. */
internal fun SemanticsNodeInteraction.performArrowClick() =
    performTouchInput { click(centerLeft + Offset(12.dp.toPx(), 0f)) }
