package io.github.bropines.birdsocks.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpacerResizeGestureTest {
    @Test
    fun fingerJitterStaysATapUntilTheSlopIsCrossed() {
        val gesture = SpacerResizeGesture(startDp = 24, density = 2f, touchSlop = 8f)
        gesture.moveBy(3f)
        gesture.moveBy(5f)
        assertNull(gesture.previewDp)
        gesture.moveBy(2f)
        assertEquals(29, gesture.previewDp)
        // Moving back before release must not cycle to the next preset.
        gesture.moveBy(-10f)
        assertEquals(24, gesture.previewDp)
    }

    @Test
    fun dragUsesTheInitialHeightAndClampsAtBothBounds() {
        val gesture = SpacerResizeGesture(startDp = 40, density = 3f, touchSlop = 12f)
        gesture.moveBy(-120f)
        assertEquals(8, gesture.previewDp)
        gesture.moveBy(420f)
        assertEquals(120, gesture.previewDp)
        gesture.moveBy(-348f)
        assertEquals(24, gesture.previewDp)
    }
}
