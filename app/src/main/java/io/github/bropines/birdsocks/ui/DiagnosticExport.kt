package io.github.bropines.birdsocks.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import io.github.bropines.birdsocks.R
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File
import java.io.OutputStream

internal fun File.isDiagnosticBundle(tmp: File): Boolean =
    parentFile == tmp && name.startsWith("netbird.debug.") && name.endsWith(".zip")

/** Also collect remnants of interrupted captures or a process killed while choosing a destination. */
internal fun cleanDiagnosticFiles(tmp: File, cache: File, now: Long) {
    val cutoff = now - 24 * 60 * 60 * 1000L
    tmp.listFiles()?.filter { it.isDiagnosticBundle(tmp) && it.lastModified() < cutoff }?.forEach { it.delete() }
    cache.listFiles()?.filter {
        (it.name == "capture.pcap" || (it.name.startsWith("birdsocks-") && it.name.endsWith(".pcap"))) &&
            it.lastModified() < cutoff
    }?.forEach { it.delete() }
}

internal fun exportDiagnostic(source: File, open: () -> OutputStream?) {
    source.inputStream().use { input ->
        checkNotNull(open()).use { output -> input.copyTo(output) }
    }
    source.delete()
}

internal fun launchDocumentPicker(launch: () -> Unit, onFailure: () -> Unit) {
    try {
        launch()
    } catch (_: RuntimeException) {
        onFailure()
    }
}

/** Keep the original until the provider has successfully closed the stream. */
@Composable
internal fun rememberDiagnosticExport(
    mime: String,
    name: String,
    onFailure: () -> Unit,
    onSaved: () -> Unit,
): (File) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        val source = path?.let(::File) ?: return@rememberLauncherForActivityResult
        if (uri == null) {
            source.delete()
            path = null
        } else {
            writing = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        exportDiagnostic(source) { context.contentResolver.openOutputStream(uri) }
                    }
                    path = null
                    onSaved()
                } catch (e: Exception) {
                    ensureActive()
                    failed = true
                    onFailure()
                } finally {
                    writing = false
                }
            }
        }
    }
    fun save(file: File) {
        failed = false
        path = file.path
        launchDocumentPicker({ picker.launch(name) }) { failed = true; onFailure() }
    }
    if (path != null && (failed || writing)) {
        AppAlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.action_save)) },
            text = { if (writing) LinearProgressIndicator() else Text(stringResource(R.string.diag_export_failed)) },
            confirmButton = {
                TextButton(enabled = !writing, onClick = { path?.let { save(File(it)) } }) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(enabled = !writing, onClick = { path?.let { File(it).delete() }; path = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    return { file -> save(file) }
}
