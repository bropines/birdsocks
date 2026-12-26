package io.github.bropines.birdsocks.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetDiscoveryTest {
    @Test fun deletionDuringDiscoveryDoesNotHideTheNextInstance() {
        val found = resolveWidgetIds(intArrayOf(21, 22, 23)) { id ->
            require(id != 22) { "Invalid AppWidget ID." }
            "widget-$id"
        }
        assertEquals(listOf("widget-21", "widget-23"), found)
    }

    @Test fun eachPassUsesTheCurrentProviderIds() {
        val active = mutableSetOf<Int>()
        fun current() = resolveWidgetIds(active.toIntArray()) { it }
        assertEquals(emptyList<Int>(), current())
        active.addAll(1..6)
        assertEquals((1..6).toList(), current())
        active.clear()
        assertEquals(emptyList<Int>(), current())
    }

    @Test(expected = IllegalStateException::class)
    fun unexpectedFailuresAreNotMistakenForDeletion() {
        resolveWidgetIds(intArrayOf(1)) { error("unexpected") }
    }
}
