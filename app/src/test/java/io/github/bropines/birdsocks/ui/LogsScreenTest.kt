package io.github.bropines.birdsocks.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class LogsScreenTest {
    private val first = LogEntry(1000, "12:00:01", "INFO", "NETBIRD", "connected")
    private val next = first.copy(unix = 2000, timestamp = "12:00:02")

    @Test fun foldsOnlyAdjacentMatchesAndShowsLatestTime() {
        val warning = next.copy(level = "WARN")
        val core = next.copy(category = "CORE")
        val rows = listOf(first, next, warning, core, first).map { LogRow.Entry(it) }
        assertEquals(listOf(LogRow.Entry(next, 2)) + rows.drop(2), foldRepeatedRows(rows))
    }

    @Test fun neverCombinesEntriesAcrossDayDivider() {
        val rows = withDayDividers(listOf(first, next.copy(unix = 200_000_000)), "Today", "Yesterday")
        assertEquals(4, rows.size)
        assertEquals(rows, foldRepeatedRows(rows))
    }

    @Test fun errorsBelongToTheirSourceAndTheErrorPage() {
        val error = first.copy(level = "ERROR")
        assertTrue(error.matchesLogCategory("NETBIRD"))
        assertTrue(error.matchesLogCategory("ERROR"))
        assertTrue(first.copy(category = "ERROR").matchesLogCategory("ERROR"))
        assertFalse(first.matchesLogCategory("ERROR"))
        assertTrue(first.matchesLogCategory("ALL"))
    }

    @Test fun readingAtTheTopKeepsTheOriginalAnchorUntilTheTailIsReached() {
        val paused = logAnchorAfterScroll(null, first, canScrollForward = true)
        assertSame(first, paused)
        assertSame(first, logAnchorAfterScroll(paused, next, canScrollForward = true))
        assertNull(logAnchorAfterScroll(paused, next, canScrollForward = false))
    }

    @Test fun countsNewMessagesEvenIfTheBufferRotatesOrMessagesFold() {
        val tail = listOf(next, next.copy(unix = 3000), next.copy(unix = 4000))
        assertEquals(2, countNewLogs(tail, next))
        assertEquals(3, countNewLogs(tail, first))
        assertEquals(0, countNewLogs(tail, null))
    }

    @Test fun decodesMultiLineDumpsButLeavesPathsUntouched() {
        assertEquals("a\nb\nc", unescapeLogDump("a\\r\\nb\\n\\nc"))
        assertEquals("C:\\network", unescapeLogDump("C:\\network"))
    }

    @Test fun highlightingPreservesBodyWithoutDuplicatingTheGutter() {
        val body = "connected ip=100.64.0.2:53 active=true"
        for (color in listOf(Color.Black, Color.White)) {
            val text = highlightLogMessage("12:00:01", "NETBIRD", body, color, withPrefix = false)
            assertEquals(body, text.text)
            assertTrue(text.spanStyles.isNotEmpty())
            assertNotEquals(logCategoryColor("NETBIRD", color), logCategoryColor("ERROR", color))
        }
    }

    @Test fun deltaEvictsOnlyMissingEntriesAndDistinguishesIdenticalMessages() {
        val records = (1L..3L).map { first.copy(seq = it) }
        val newer = mergeLogDelta(records.take(2), LogDelta(first = 2, entries = records.takeLast(1)))
        assertEquals(records.drop(1), newer)
        assertEquals(1, countNewLogs(newer, records[1]))
        assertSame(newer, mergeLogDelta(newer, LogDelta(first = 2)))
        assertTrue(mergeLogDelta(newer, LogDelta(reset = true)).isEmpty())
    }

    @Test fun exportingOnlySelectedRowsRemovesProxyCredentials() {
        val text = exportRows(listOf(first.copy(message = "socks5h://user:secret@localhost:1080")))
        assertFalse(text.contains("secret"))
        assertTrue(text.contains("localhost:1080"))
    }

    @Test fun daemonClearRemovesOnlyLogFiles() {
        val dir = java.nio.file.Files.createTempDirectory("daemon-logs").toFile()
        try {
            val active = dir.resolve("client.log").apply { writeText("old") }
            val archived = dir.resolve("client-2026-05-21T10-30-45.000.log.gz").apply { writeText("old") }
            val state = dir.resolve("client.json").apply { writeText("keep") }
            clearDaemonFiles(dir)
            assertEquals("", active.readText())
            assertFalse(archived.exists())
            assertEquals("keep", state.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
