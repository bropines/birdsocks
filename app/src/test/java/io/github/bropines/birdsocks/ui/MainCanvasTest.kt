package io.github.bropines.birdsocks.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.bropines.birdsocks.core.MainItem
import org.junit.Assert.assertEquals
import org.junit.Test

class MainCanvasTest {
    @Test
    fun sizeAndRemoveUseOppositeCornersWhenBothButtonsCannotFitAcross() {
        val target = IntSize(48, 48)
        val narrow = IntSize(64, 96)
        val tile = MainItem.PEERS
        assertEquals(IntOffset.Zero, tile.removeAlignment.align(target, narrow, LayoutDirection.Ltr))
        assertEquals(IntOffset(16, 48), tile.sizeAlignment.align(target, narrow, LayoutDirection.Ltr))
        assertEquals(IntOffset(16, 0), tile.removeAlignment.align(target, narrow, LayoutDirection.Rtl))
        assertEquals(IntOffset(0, 48), tile.sizeAlignment.align(target, narrow, LayoutDirection.Rtl))
        // Settings has only one button, so there is no need to move it.
        assertEquals(IntOffset(16, 0), MainItem.SETTINGS.sizeAlignment.align(target, narrow, LayoutDirection.Ltr))
        assertEquals(IntOffset(48, 0), tile.sizeAlignment.align(target, IntSize(96, 96), LayoutDirection.Ltr))
    }

    @Test
    fun spacerRemovalTracksTheCenterOfItsOwnSlot() {
        val target = IntSize(48, 48)
        val alignment = MainItem.SPACER.removeAlignment
        assertEquals(IntOffset(252, 0), alignment.align(target, IntSize(300, 48), LayoutDirection.Ltr))
        assertEquals(IntOffset(0, 36), alignment.align(target, IntSize(300, 120), LayoutDirection.Rtl))
    }
}
