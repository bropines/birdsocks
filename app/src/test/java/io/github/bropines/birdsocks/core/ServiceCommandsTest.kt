package io.github.bropines.birdsocks.core

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceCommandsTest {
    @Test fun delayedCallbacksAndOldStartsCannotUndoStop() {
        val work = ArrayDeque<Runnable>()
        val main = ArrayDeque<Runnable>()
        val commands = ServiceCommands(Executor { work.addLast(it) }) { main.addLast(it) }
        val actions = mutableListOf<String>()
        val old = commands.generation
        commands.post(old) { actions.add("stale notification") }
        commands.submit(old) { actions.add("stale start") }
        commands.invalidate()
        commands.shutdown { actions.add("stop") }
        commands.submit(commands.generation) { actions.add("start") }
        work.forEach { it.run() }
        main.forEach { it.run() }
        assertEquals(listOf("stop", "start"), actions)
    }
}
