package org.iloni.swell.ui.profiles

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class BesideButtonTest {
    private fun place(
        button: IntRect,
        isBeside: Boolean,
        window: IntSize,
        height: Int = 300,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) = BesideButton(button, isBeside, top = 40.dp, Density(1f))
        .calculatePosition(IntRect.Zero, window, direction, IntSize(320, height))

    private val cover = IntSize(411, 960)
    private val unfolded = IntSize(750, 830)

    @Test
    fun `it ends with the button and lies above it`() {
        assertEquals(IntOffset(33, 568), place(IntRect(297, 880, 353, 936), isBeside = false, cover))
    }

    @Test
    fun `it lies beside a button in the rail, on either side`() {
        assertEquals(IntOffset(104, 500), place(IntRect(20, 744, 76, 800), isBeside = true, unfolded))
        val right = IntRect(674, 744, 730, 800)
        assertEquals(IntOffset(326, 500), place(right, isBeside = true, unfolded, direction = LayoutDirection.Rtl))
    }

    @Test
    fun `it stays inside of a window that has little room`() {
        val button = IntRect(200, 150, 256, 206)
        assertEquals(IntOffset(16, 40), place(button, isBeside = false, IntSize(320, 230), height = 200))
        assertEquals(200, BesideButton(button, isBeside = false, top = 40.dp, Density(1f)).highest)
    }
}
