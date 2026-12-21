package io.github.bropines.birdsocks.core

import org.junit.Assert.*
import org.junit.Test

class TunDeviceTest {
    @Test fun staleServiceCannotStopCurrentDevice() {
        val owner = TunOwner<Any>()
        val first = Any()
        val second = Any()
        val stopped = mutableListOf<Any>()
        owner.claim(first) { stopped.add(it) }
        owner.claim(second) { stopped.add(it) }
        owner.release(first) { fail("old owner") }
        owner.release(second) { stopped.add(second) }
        assertEquals(listOf(first, second), stopped)
    }

    @Test fun localInterfacePreservesHostBits() {
        assertEquals("198.18.0.1" to 24, hevAddress("198.18.0.1/24"))
        assertEquals("198.18.0.1" to 32, hevAddress("198.18.0.1"))
        for (invalid in listOf("127.0.0.1", "0.0.0.0", "224.1.1.1", "1.1.1.1/33", "::1", "host")) {
            assertNull(hevAddress(invalid))
        }
    }
}
