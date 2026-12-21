package io.github.bropines.birdsocks.ui

import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.admin.api.HttpRequest
import io.github.bropines.birdsocks.admin.showAdminDetails
import io.github.bropines.birdsocks.admin.showAdminRail
import io.github.bropines.birdsocks.core.AppJson
import io.github.bropines.birdsocks.core.EventHistory
import io.github.bropines.birdsocks.models.NbEvent
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException

class DiagnosticSafetyTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun failedExportRetainsSourceUntilProviderClosesSuccessfully() {
        val file = folder.newFile().apply { writeText("capture") }
        assertTrue(runCatching { exportDiagnostic(file) { null } }.isFailure)
        assertTrue(file.exists())
        val broken = object : ByteArrayOutputStream() {
            override fun close() { throw IOException() }
        }
        assertTrue(runCatching { exportDiagnostic(file) { broken } }.isFailure)
        assertTrue(file.exists())
        val output = ByteArrayOutputStream()
        exportDiagnostic(file) { output }
        assertEquals("capture", output.toString())
        assertFalse(file.exists())
    }

    @Test fun staleCleanupLeavesCurrentAndUnrelatedFilesAlone() {
        val tmp = folder.newFolder()
        val cache = folder.newFolder()
        val stale = tmp.resolve("netbird.debug.42.zip").apply { writeText("old"); setLastModified(1000L) }
        val capture = cache.resolve("birdsocks-12.pcap").apply { writeText("old"); setLastModified(1000L) }
        val unrelated = tmp.resolve("user.zip").apply { writeText("other"); setLastModified(1000L) }
        val fresh = cache.resolve("birdsocks-23.pcap").apply { writeText("new") }
        cleanDiagnosticFiles(tmp, cache, System.currentTimeMillis())
        assertFalse(stale.exists())
        assertFalse(capture.exists())
        assertTrue(unrelated.exists())
        assertTrue(fresh.exists())
    }

    @Test fun unavailablePickerReportsFailure() {
        var failures = 0
        launchDocumentPicker({ throw SecurityException() }) { failures++ }
        launchDocumentPicker({}) { failures++ }
        assertEquals(1, failures)
    }

    @Test fun traceValidatesPortsAndBindsDirectionToQuery() {
        val query = TraceQuery("peer", "self", false, "tcp", "22")
        for (invalid in listOf("", "0", "99999", "65536", "-1")) assertNull(query.copy(port = invalid).destinationPort)
        assertEquals(65535, query.copy(port = "65535").destinationPort)
        assertEquals(0, query.copy(protocol = "icmp", port = "").destinationPort)
        assertNotEquals(query, query.copy(inbound = true))
    }

    @Test fun eventReplayCannotRestoreClearedMessagesOrCopyThemBetweenProfiles() {
        val one = NbEvent(id = "a", message = "private")
        val two = NbEvent(id = "b", message = "other")
        val (history, fresh) = EventHistory().add("work", listOf(one, one))
        assertEquals(listOf(one), fresh)
        val (both, newlyAdded) = history.add("home", listOf(one, two))
        assertEquals(listOf(two), newlyAdded)
        assertEquals(listOf(one), both.profiles["work"])
        assertEquals(listOf(two), both.profiles["home"])
        val saved = AppJson.encodeToString(both.clear("work"))
        assertFalse(saved.contains("private"))
        val restored = AppJson.decodeFromString<EventHistory>(saved)
        assertTrue(restored.add("work", listOf(one, two)).second.isEmpty())
    }

    @Test fun adminRequestLogCannotExposeResourceIdQueryOrPayload() {
        val request = HttpRequest("POST", "https://example.org/api/users/secret/tokens?key=secret", body = "secret")
        assertEquals("POST", request.toString())
    }

    @Test fun adminKeepsSheetsOnPhonesAndSupportsBookFold() {
        val phone = WindowLayout(400.dp, 900.dp)
        assertFalse(phone.showAdminRail)
        assertFalse(phone.showAdminDetails)
        assertTrue(WindowLayout(1200.dp, 900.dp).showAdminDetails)
        assertTrue(WindowLayout(810.dp, 900.dp, Fold.Vertical(400.dp, 410.dp)).showAdminDetails)
        assertFalse(WindowLayout(1200.dp, 900.dp, Fold.Horizontal(440.dp, 460.dp)).showAdminRail)
    }
}
