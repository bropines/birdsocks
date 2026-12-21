package io.github.bropines.birdsocks.ui
import io.github.bropines.birdsocks.R
import androidx.compose.ui.res.stringResource

import io.github.bropines.birdsocks.core.*

import java.io.File
import java.io.RandomAccessFile
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import appctr.Appctr
import io.github.bropines.birdsocks.ui.theme.BirdSocksTheme
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import androidx.compose.material3.pulltorefresh.PullToRefreshBox

/**
 * One log line as the Go bridge reports it. [unix] is epoch milliseconds and
 * the key the merged list is ordered by; [timestamp] is the `HH:MM:SS` shown.
 */
@Serializable
data class LogEntry(
    @SerialName("unix") val unix: Long = 0L,
    @SerialName("timestamp") val timestamp: String = "",
    @SerialName("level") val level: String = "",
    @SerialName("category") val category: String = "",
    @SerialName("message") val message: String = "",
    @SerialName("seq") val seq: Long = 0
)

@Serializable
internal data class LogDelta(
    @SerialName("gen") val gen: Long = 0L,
    @SerialName("reset") val reset: Boolean = false,
    @SerialName("first") val first: Long = 0L,
    @SerialName("last") val last: Long = 0L,
    @SerialName("entries") val entries: List<LogEntry> = emptyList()
)

/**
 * The bridge's buffer as the Logs screen holds it, brought up to date by [delta]: replaced on
 * a reset, otherwise trimmed where the buffer trimmed itself and extended by the new entries.
 * The same list comes back when nothing changed, so the screen can tell.
 */
internal fun mergeLogDelta(current: List<LogEntry>, delta: LogDelta): List<LogEntry> {
    if (delta.reset) return delta.entries
    val kept = if (current.isNotEmpty() && current.first().seq < delta.first) current.dropWhile { it.seq < delta.first } else current
    return if (delta.entries.isEmpty()) kept else kept + delta.entries
}

/** Where the Logs screen's read of the bridge's buffer stands, between two reads. */
private class GoLogCursor {
    var gen = -1L
    var seq = 0L
    var entries: List<LogEntry> = emptyList()
}

private enum class ExportAction { SAVE, COPY }

internal class LogExport : androidx.lifecycle.ViewModel() {
    var pending: List<LogEntry>? = null
}

class LogsActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_CATEGORY = "category"

        /** The Logs screen with one category picked, e.g. NETBIRD. */
        fun intent(context: Context, category: String): Intent =
            Intent(context, LogsActivity::class.java).putExtra(EXTRA_CATEGORY, category)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val category = intent.getStringExtra(EXTRA_CATEGORY) ?: "ALL"
        val export = androidx.lifecycle.ViewModelProvider(this)[LogExport::class.java]
        setContent {
            BirdSocksTheme {
                LogsScreen(onBack = { finish() }, initialCategory = category, export = export)
            }
        }
    }
}

/** What a pasted log starts with: enough to tell builds and devices apart. */
fun getDebugHeader(context: Context): String = buildString {
    appendLine("BirdSocks ${io.github.bropines.birdsocks.BuildConfig.VERSION_NAME}, NetBird ${runCatching { Appctr.coreVersion() }.getOrDefault("?")}")
    appendLine("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
    appendLine("Daemon: ${io.github.bropines.birdsocks.core.NetbirdState.daemon.value}, ${io.github.bropines.birdsocks.core.NetbirdState.status.value?.status ?: "no status"}")
    appendLine()
}

/**
 * The category of the daemon's own lines, its output as the bridge files it
 * (appctr/core.go). CORE is the app. Clearing works by this split: the
 * daemon's lines, the app's, or everything.
 */
private const val DAEMON_CATEGORY = "NETBIRD"

/** What one Clear removes. */
private enum class ClearScope { ALL, APP, DAEMON }

/** Preference: whether the Logs screen also shows the process's own logcat. */
private const val LOGCAT_PREF = "logs_include_logcat"
private const val LOGCAT_CATEGORY = "LOGCAT"

/**
 * The app's own logcat: what the Kotlin side writes with android.util.Log, plus
 * the platform's lines for this process. An app may read its own without any
 * permission; `--pid` keeps it to this process. Optional, because Compose and
 * the platform are chatty, and off by default.
 */
private object LogcatSource {
    private const val MAX_LINES = 600

    /** `-v epoch`: `1757340000.123  pid  tid L Tag: message` */
    private val lineRegex = Regex("""^\s*(\d+)\.(\d{3})\s+\d+\s+\d+\s+([VDIWEF])\s+(.*?)\s*:\s?(.*)$""")

    fun rawText(): String = try {
        val pid = android.os.Process.myPid()
        val proc = ProcessBuilder("logcat", "-d", "-v", "epoch", "--pid=$pid", "-t", MAX_LINES.toString())
            .redirectErrorStream(true).start()
        val text = proc.inputStream.bufferedReader().readText()
        proc.waitFor()
        text
    } catch (e: Exception) {
        ""
    }

    /** Entries newer than [since] (epoch millis); the level follows logcat's priority letter. */
    fun entries(since: Long): List<LogEntry> {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US)
        val out = ArrayList<LogEntry>()
        for (line in rawText().lineSequence()) {
            val m = lineRegex.matchEntire(line) ?: continue
            val unix = m.groupValues[1].toLong() * 1000 + m.groupValues[2].toLong()
            if (unix <= since || m.groupValues[4].trim() == "GoLog") continue
            val level = when (m.groupValues[3]) {
                "E", "F" -> "ERROR"
                "W" -> "WARN"
                else -> "INFO"
            }
            out += LogEntry(
                unix = unix,
                timestamp = time.format(Date(unix)),
                level = level,
                category = LOGCAT_CATEGORY,
                message = "${m.groupValues[4]}: ${m.groupValues[5]}"
            )
        }
        return out
    }
}

private val LogFilterChipsMaxWidth = 560.dp

/** One row of the list: an entry, or the divider that opens a new day. */
internal sealed interface LogRow {
    /** [repeats]: how many lines in a row said the same thing; this one is the last of them. */
    data class Entry(val log: LogEntry, val repeats: Int = 1) : LogRow
    data class Day(val label: String) : LogRow
}

/**
 * Inserts a day divider before the first entry of each day, but only when the
 * list spans more than one day. Every line shows just `HH:MM:SS`, and the Go
 * buffer lives as long as the app process — with the phone on for two days,
 * yesterday's "16:43" and today's "11:27" are otherwise indistinguishable.
 */
internal fun withDayDividers(logs: List<LogEntry>, today: String, yesterday: String): List<LogRow> {
    if (logs.isEmpty()) return emptyList()
    val cal = Calendar.getInstance()
    fun dayOf(unix: Long): Long {
        cal.timeInMillis = unix
        return cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR)
    }
    val days = HashSet<Long>()
    for (log in logs) if (log.unix != 0L) days.add(dayOf(log.unix))
    if (days.size < 2) return logs.map { LogRow.Entry(it) }

    val now = System.currentTimeMillis()
    val todayDay = dayOf(now)
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayDay = dayOf(cal.timeInMillis)
    val dateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)
    val rows = ArrayList<LogRow>(logs.size + days.size)
    var lastDay = -1L
    for (log in logs) {
        if (log.unix != 0L) {
            val day = dayOf(log.unix)
            if (day != lastDay) {
                lastDay = day
                rows.add(LogRow.Day(when (day) {
                    todayDay -> today
                    yesterdayDay -> yesterday
                    else -> dateFormat.format(Date(log.unix))
                }))
            }
        }
        rows.add(LogRow.Entry(log))
    }
    return rows
}

/**
 * Lines in a row that say the same thing — the same source, level and words, at other times —
 * as one row carrying how many there were and the latest time: a keepalive every few seconds
 * was a screen of one sentence.
 */
internal fun foldRepeatedRows(rows: List<LogRow>): List<LogRow> {
    if (rows.size < 2) return rows
    val out = ArrayList<LogRow>(rows.size)
    for (row in rows) {
        val last = out.lastOrNull()
        if (row is LogRow.Entry && last is LogRow.Entry &&
            last.log.message == row.log.message && last.log.category == row.log.category && last.log.level == row.log.level
        ) {
            out[out.size - 1] = LogRow.Entry(row.log, last.repeats + row.repeats)
        } else out.add(row)
    }
    return out
}

/**
 * An entry longer than [FOLD_OVER_LINES] lines — a netmap dump, a panic — is
 * shown as its first [FOLDED_LINES] lines until tapped, so one dump does not
 * push a screen of real lines out of view.
 */
private const val FOLD_OVER_LINES = 6
private const val FOLDED_LINES = 3

/** Identity of an entry across refreshes, for the set of unfolded ones. */
private fun foldKey(log: LogEntry): Long = log.seq.takeIf { it > 0 } ?: (log.unix * 31 + log.message.hashCode())

private const val LOGCAT_CUTOFF = "logs_logcat_cutoff"

internal fun clearDaemonFiles(dir: File) {
    // The running logger holds its active descriptor open in append mode.
    // Unlink only rotations. Truncate the live inode without interrupting it.
    val active = File(dir, "client.log")
    if (active.exists()) RandomAccessFile(active, "rw").use { it.setLength(0) }
    val rotation = Regex("""client(?:-\d{4}-\d{2}-\d{2}T[\d.:-]+\.log|\.log\.\d+)(?:\.gz)?""")
    dir.listFiles()?.filter { it.isFile && rotation.matches(it.name) }?.forEach { check(it.delete()) }
}

private val proxyUserInfo = Regex("""(?i)(https?|socks5h?)://[^/\s@]+@""")

internal fun exportRows(entries: List<LogEntry>): String = buildString {
    val day = SimpleDateFormat("yyyy/MM/dd ", Locale.US)
    for (entry in entries) {
        if (entry.unix > 0) append(day.format(Date(entry.unix)))
        append("${entry.timestamp} [${entry.level}] [${entry.category}] ")
        appendLine(proxyUserInfo.replace(entry.message, "$1://[redacted]@"))
    }
}

/**
 * Upper bound on what Copy hands to the clipboard. A ClipData travels in a
 * single Binder transaction (about 1 MB, strings as UTF-16), so a daemon log
 * of a few hundred KB made setPrimaryClip fail and nothing was copied at all.
 */
private const val CLIPBOARD_LOG_LIMIT = 400 * 1024

private const val CLIPBOARD_TRUNCATED_MARKER =
    "[... log is large: only the tail is on the clipboard; Save exports the complete log ...]\n"

/** Drops the beginning of [text] so that at most [maxChars] remain, cutting at a line boundary. */
private fun cutToTail(text: String, maxChars: Int): String {
    if (text.length <= maxChars) return text
    val cut = text.length - maxChars.coerceAtLeast(0)
    val nl = text.indexOf('\n', cut)
    return if (nl >= 0) text.substring(nl + 1) else text.substring(cut)
}

/**
 * The app and NetBird buffer for the clipboard, capped at
 * [CLIPBOARD_LOG_LIMIT] characters. Keep the header and newest lines.
 * @return the text and whether anything was left out.
 */
private fun buildClipboardLogString(context: Context, entries: List<LogEntry>): Pair<String, Boolean> {
    val header = getDebugHeader(context)
    val budget = CLIPBOARD_LOG_LIMIT - header.length - CLIPBOARD_TRUNCATED_MARKER.length
    var goLogs = exportRows(entries)
    val truncated = goLogs.length > budget
    if (truncated) goLogs = cutToTail(goLogs, budget)
    val text = buildString {
        append(header)
        if (truncated) append(CLIPBOARD_TRUNCATED_MARKER)
        append(goLogs)
    }
    return text to truncated
}


internal fun LogEntry.matchesLogCategory(category: String): Boolean = when (category) {
    "ALL" -> true
    "ERROR" -> this.category == "ERROR" || level == "ERROR"
    else -> this.category == category
}

internal fun countNewLogs(logs: List<LogEntry>, anchor: LogEntry?): Int {
    if (anchor == null) return 0
    return logs.size - logs.lastIndexOf(anchor) - 1
}

/** Only the end of a scroll changes follow mode. New entries alone must not pause it. */
internal fun logAnchorAfterScroll(anchor: LogEntry?, latest: LogEntry?, canScrollForward: Boolean): LogEntry? =
    if (canScrollForward) anchor ?: latest else null

private class LogPage {
    val list = LazyListState()
    var anchor by mutableStateOf<LogEntry?>(null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogsScreen(onBack: () -> Unit, initialCategory: String = "ALL", export: LogExport = remember { LogExport() }) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val previewLogs = LocalDemo.current?.logs
    val inPreview = androidx.compose.ui.platform.LocalInspectionMode.current || previewLogs != null
    var allLogs by remember { mutableStateOf(previewLogs.orEmpty()) }
    var loaded by remember { mutableStateOf(inPreview) }
    var searchQuery by remember { mutableStateOf("") }
    var unfolded by remember { mutableStateOf(emptySet<Long>()) }
    var overflowOpen by remember { mutableStateOf(false) }
    var copiedAck by remember { mutableStateOf(false) }
    var includeLogcat by remember { mutableStateOf(GlobalSettings.getBoolean(context, LOGCAT_PREF, false)) }
    var logcatSince by remember { mutableLongStateOf(GlobalSettings.getLong(context, LOGCAT_CUTOFF, 0L)) }
    val cursor = remember { GoLogCursor() }
    var action by remember { mutableStateOf<ExportAction?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    val reads = remember { Mutex() }
    val hasAdmin = remember(allLogs) { initialCategory == "ADMIN" || allLogs.any { it.category == "ADMIN" } }
    val categoryItems = remember(includeLogcat, hasAdmin) {
        val list = mutableListOf(
            SegmentedChipItem("ALL", Icons.AutoMirrored.Filled.List),
            SegmentedChipItem("ERROR", Icons.Default.Error, containerColor = Color(0xFFEF5350).copy(alpha = 0.25f), contentColor = Color(0xFFEF5350)),
            SegmentedChipItem("CORE", Icons.Default.Memory, containerColor = Color(0xFF42A5F5).copy(alpha = 0.25f), contentColor = Color(0xFF1E88E5)),
            SegmentedChipItem("NETBIRD", Icons.Default.VpnLock, containerColor = Color(0xFF66BB6A).copy(alpha = 0.25f), contentColor = Color(0xFF43A047))
        )
        if (hasAdmin) list.add(SegmentedChipItem("ADMIN", Icons.Default.AdminPanelSettings))
        if (includeLogcat) {
            list.add(SegmentedChipItem(LOGCAT_CATEGORY, Icons.Default.BugReport, containerColor = Color(0xFF26A69A).copy(alpha = 0.25f), contentColor = Color(0xFF26A69A)))
        }
        list.toList()
    }
    val categories = remember(categoryItems) { categoryItems.map { it.title } }


    val countedItems = remember(categoryItems, allLogs) {
        categoryItems.map { item -> item.copy(count = allLogs.count { it.matchesLogCategory(item.title) }) }
    }
    val pager = rememberPagerState(initialPage = categories.indexOf(initialCategory).coerceAtLeast(0)) { categories.size }
    val selected = categories.getOrElse(pager.currentPage) { "ALL" }
    val today = stringResource(R.string.logs_day_today)
    val yesterday = stringResource(R.string.logs_day_yesterday)
    val pages = remember(searchQuery) { mutableMapOf<String, LogPage>() }
    val current = pages.getOrPut(selected) { LogPage() }
    val matching = remember(allLogs, searchQuery) {
        if (searchQuery.isEmpty()) allLogs else allLogs.filter { it.message.contains(searchQuery, ignoreCase = true) }
    }
    val visible = remember(matching, selected) { matching.filter { it.matchesLogCategory(selected) } }

    val saveFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val snapshot = export.pending
        export.pending = null
        uri?.let {
            if (snapshot == null) {
                Toast.makeText(context, R.string.logs_retry, Toast.LENGTH_LONG).show()
                return@let
            }
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val fullLog = getDebugHeader(context) + exportRows(snapshot)
                    checkNotNull(context.contentResolver.openOutputStream(it)).use { os ->
                        OutputStreamWriter(os).use { writer -> writer.write(fullLog) }
                    }
                    withContext(Dispatchers.Main) { Toast.makeText(context, context.getString(R.string.logs_saved), Toast.LENGTH_SHORT).show() }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) { Toast.makeText(context, context.getString(R.string.error_generic, e.message), Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    // Serialize clears and reads so an old snapshot cannot put cleared entries back.
    suspend fun loadLogsData(manual: Boolean = false) {
        if (manual) isRefreshing = true
        try {
            reads.withLock {
                val logcat = includeLogcat
                val since = logcatSince
                val entries = withContext(Dispatchers.IO) {
                    val delta = runCatching { AppJson.decodeFromString<LogDelta>(Appctr.getLogsJSONSince(cursor.gen, cursor.seq)) }
                        .getOrNull() ?: return@withContext null
                    val logs = mergeLogDelta(cursor.entries, delta)
                    cursor.gen = delta.gen
                    cursor.seq = delta.last
                    cursor.entries = logs
                    if (logcat) (logs + LogcatSource.entries(since)).sortedBy { it.unix } else logs
                }
                if (entries != null && logcat == includeLogcat) allLogs = entries
                loaded = true
            }
        } finally {
            if (manual) isRefreshing = false
        }
    }

    fun clearLogs(scope: ClearScope) {
        coroutineScope.launch {
            reads.withLock {
                val cutoff = System.currentTimeMillis()
                val cleared = withContext(Dispatchers.IO) {
                    runCatching {
                        when (scope) {
                            ClearScope.ALL -> Appctr.clearLogs()
                            ClearScope.APP -> Appctr.clearLogsWhere(DAEMON_CATEGORY, true)
                            ClearScope.DAEMON -> Appctr.clearLogsWhere(DAEMON_CATEGORY, false)
                        }
                        if (scope != ClearScope.APP) clearDaemonFiles(File(context.filesDir, "netbird"))
                    }.isSuccess
                }
                if (scope != ClearScope.DAEMON) {
                    logcatSince = cutoff
                    GlobalSettings.setLong(context, LOGCAT_CUTOFF, cutoff)
                }
                export.pending = null
                allLogs = when (scope) {
                    ClearScope.ALL -> emptyList()
                    ClearScope.APP -> allLogs.filter { it.category == DAEMON_CATEGORY }
                    ClearScope.DAEMON -> allLogs.filter { it.category != DAEMON_CATEGORY }
                }
                pages.values.forEach { it.anchor = null }
                unfolded = emptySet()
                Toast.makeText(context, if (cleared) R.string.logs_cleared else R.string.logs_clear_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, includeLogcat) {
        if (!inPreview) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                loadLogsData()
                delay(2000)
            }
        }
    }

    fun copyLogs(snapshot: List<LogEntry>) {
        coroutineScope.launch {
            val (text, truncated) = withContext(Dispatchers.IO) { buildClipboardLogString(context, snapshot) }
            try {
                SensitiveClipboard.copy(context, "BirdSocks Logs", text, sensitive = true)
                copiedAck = true
                Toast.makeText(context, if (truncated) R.string.logs_copied_tail else R.string.logs_copied,
                    if (truncated) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.error_generic, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }
    action?.let { operation ->
        fun choose(snapshot: List<LogEntry>) {
            action = null
            if (operation == ExportAction.COPY) {
                copyLogs(snapshot)
            } else {
                export.pending = snapshot
                try {
                    saveFileLauncher.launch("birdsocks_logs_${System.currentTimeMillis()}.txt")
                } catch (_: Exception) {
                    export.pending = null
                    Toast.makeText(context, R.string.logs_retry, Toast.LENGTH_LONG).show()
                }
            }
        }
        AppAlertDialog(
            onDismissRequest = { action = null },
            title = { Text(context.getString(if (operation == ExportAction.COPY) R.string.action_copy else R.string.action_save)) },
            text = { Text(context.getString(R.string.logs_warning)) },
            confirmButton = { TextButton(onClick = { choose(visible) }) { Text(context.getString(R.string.logs_filtered, visible.size)) } },
            dismissButton = { TextButton(onClick = { choose(allLogs) }) { Text(context.getString(R.string.logs_everything, allLogs.size)) } }
        )
    }
    LaunchedEffect(copiedAck) {
        if (copiedAck) {
            delay(1500)
            copiedAck = false
        }
    }

    val window = rememberWindowLayout()
    val filtersInOneRow = !window.isPhone && window.widthClass >= WindowWidthClass.EXPANDED
    PredictiveBackContainer(onBack = onBack, popsInAppState = false) {
        Scaffold(
            topBar = {
                Column {
                    AppTopBar(
                        title = stringResource(R.string.logs_title),
                        onBack = onBack,
                        actions = {
                            IconButton(onClick = { action = ExportAction.COPY }) {
                                PopSwap(copiedAck, label = "logsCopyAck") { done ->
                                    if (done) Icon(Icons.Default.Check, stringResource(R.string.logs_copied), tint = MaterialTheme.colorScheme.primary)
                                    else Icon(Icons.Default.ContentCopy, stringResource(R.string.action_copy))
                                }
                            }
                            IconButton(onClick = { action = ExportAction.SAVE }) {
                                Icon(Icons.Default.Save, stringResource(R.string.action_save))
                            }
                            Box {
                                IconButton(onClick = { overflowOpen = true }) {
                                    Icon(Icons.Default.MoreVert, stringResource(R.string.logs_more))
                                }
                                DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(context.getString(R.string.logs_cd_logcat)) },
                                        leadingIcon = { Icon(Icons.Default.BugReport, null) },
                                        trailingIcon = { Checkbox(checked = includeLogcat, onCheckedChange = null) },
                                        onClick = {
                                            overflowOpen = false
                                            coroutineScope.launch {
                                                if (selected == LOGCAT_CATEGORY) pager.scrollToPage(0)
                                                includeLogcat = !includeLogcat
                                                GlobalSettings.setBoolean(context, LOGCAT_PREF, includeLogcat)
                                                if (!includeLogcat) allLogs = allLogs.filterNot { it.category == LOGCAT_CATEGORY }
                                            }
                                        }
                                    )
                                    HorizontalDivider()
                                    Text(context.getString(R.string.action_clear), style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                    for ((scope, label) in listOf(
                                        ClearScope.ALL to R.string.logs_clear_all,
                                        ClearScope.APP to R.string.logs_clear_app,
                                        ClearScope.DAEMON to R.string.logs_clear_daemon
                                    )) {
                                        DropdownMenuItem(
                                            text = { Text(context.getString(label)) },
                                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                                            onClick = { overflowOpen = false; clearLogs(scope) }
                                        )
                                    }
                                }
                            }
                        }
                    )
                    val chips: @Composable (Modifier) -> Unit = { modifier ->
                        ScrollableSlidingSegmentedChips(
                            items = countedItems,
                            selectedIndex = pager.currentPage.coerceIn(categories.indices),
                            positionOffset = pager.currentPage + pager.currentPageOffsetFraction,
                            onOptionSelected = { index -> coroutineScope.launch { pager.animateScrollToPage(index) } },
                            modifier = modifier, height = 36.dp
                        )
                    }
                    val search: @Composable (Modifier) -> Unit = { modifier ->
                        CompactSearchBar(value = searchQuery, onValueChange = { searchQuery = it },
                            placeholderText = stringResource(R.string.logs_search_placeholder), modifier = modifier)
                    }
                    if (filtersInOneRow) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            search(Modifier.weight(1f))
                            chips(Modifier.widthIn(max = LogFilterChipsMaxWidth))
                        }
                    } else {
                        search(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        chips(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp))
                    }
                }
            },
            floatingActionButton = {
                AnimatedVisibility(
                    visible = current.anchor != null && visible.isNotEmpty(),
                    enter = scaleIn(popSpring()) + fadeIn(), exit = scaleOut(softSpring()) + fadeOut()
                ) {
                    val fresh = countNewLogs(visible, current.anchor)
                    val jump = { current.anchor = null }
                    if (fresh == 0) {
                        SmallFloatingActionButton(onClick = jump) {
                            Icon(Icons.Default.ArrowDownward, stringResource(R.string.logs_cd_jump_to_end))
                        }
                    } else {
                        ExtendedFloatingActionButton(
                            onClick = jump, icon = { Icon(Icons.Default.ArrowDownward, null) },
                            text = { RollingText(stringResource(R.string.logs_jump_new, fresh)) },
                            containerColor = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.heightIn(max = 44.dp)
                        )
                    }
                }
            }
        ) { padding ->
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { coroutineScope.launch { loadLogsData(true) } },
                modifier = Modifier.fillMaxSize().padding(padding).pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val zoom = event.calculateZoom()
                            if (event.changes.size > 1 && kotlin.math.abs(zoom - 1f) > 0.002f) {
                                scale = (scale * zoom).coerceIn(0.5f, 4f)
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
            ) {
                HorizontalPager(state = pager, key = { categories[it] }, modifier = Modifier.fillMaxSize()) { index ->
                    val category = categories[index]
                    val page = pages.getOrPut(category) { LogPage() }
                    val entries = if (selected == category) visible else remember(matching, category) {
                        matching.filter { it.matchesLogCategory(category) }
                    }
                    val rows = remember(entries, today, yesterday) {
                        foldRepeatedRows(withDayDividers(entries, today, yesterday))
                    }
                    val state = page.list
                    val latest by rememberUpdatedState(entries.lastOrNull())
                    LaunchedEffect(state) {
                        var wasScrolling = false
                        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
                            if (wasScrolling && !scrolling) {
                                page.anchor = logAnchorAfterScroll(page.anchor, latest, state.canScrollForward)
                            }
                            wasScrolling = scrolling
                        }
                    }
                    // Last entry, not list size: a full ring buffer replaces old lines in place.
                    LaunchedEffect(rows.lastOrNull(), page.anchor, state) {
                        if (page.anchor == null && rows.isNotEmpty() && !state.isScrollInProgress) {
                            state.scrollToItem(rows.lastIndex)
                        }
                    }
                    if (loaded && rows.isEmpty()) {
                        LazyColumn(Modifier.fillMaxSize()) {
                            item {
                                val fill = Modifier.fillParentMaxSize()
                                when {
                                    allLogs.isNotEmpty() && searchQuery.isNotEmpty() -> EmptyState(
                                        icon = Icons.Default.SearchOff, text = stringResource(R.string.state_nothing_found),
                                        modifier = fill, actionLabel = stringResource(R.string.state_clear_search),
                                        onAction = { searchQuery = "" }
                                    )
                                    allLogs.isNotEmpty() && category != "ALL" -> EmptyState(
                                        icon = Icons.Default.FilterAltOff, text = stringResource(R.string.state_logs_category_empty, category),
                                        modifier = fill, actionLabel = stringResource(R.string.state_show_all),
                                        onAction = { coroutineScope.launch { pager.animateScrollToPage(0) } }
                                    )
                                    else -> EmptyState(icon = Icons.Default.Description, text = stringResource(R.string.state_logs_empty), modifier = fill)
                                }
                            }
                        }
                    } else SelectionContainer {
                        LazyColumn(state = state, contentPadding = PaddingValues(bottom = 72.dp),
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp).tvScrollPastStops(state)) {
                            itemsIndexed(rows, key = { index, row ->
                                (row as? LogRow.Entry)?.log?.seq?.takeIf { it > 0 } ?: "local-$index"
                            }, contentType = { _, row -> row::class }) { _, row ->
                                when (row) {
                                    is LogRow.Day -> DayDivider(row.label)
                                    is LogRow.Entry -> {
                                        val key = foldKey(row.log)
                                        LogEntryRow(row.log, scale, key in unfolded,
                                            onToggle = { unfolded = if (key in unfolded) unfolded - key else unfolded + key },
                                            repeats = row.repeats)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayDivider(label: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        HorizontalDivider(modifier = Modifier.weight(1f))
    }
}

/**
 * One entry, in columns: a stripe in its source's colour down the left, the time with the
 * source's short name beside it, then the words, coloured (highlightLogMessage). An error sits
 * on a red wash and a warning on a warm one, so they are found while scrolling; lines that
 * repeated carry ×N. [onToggle] folds and unfolds a long one.
 */
@Composable
private fun LogEntryRow(log: LogEntry, scale: Float, expanded: Boolean, onToggle: () -> Unit, repeats: Int = 1) {
    val context = LocalContext.current
    val defaultColor = MaterialTheme.colorScheme.onSurface
    val hintColor = MaterialTheme.colorScheme.primary
    // A reply logged with its line breaks as text (\r\n) is unfolded into lines first, so it folds.
    val message = remember(log.message) { unescapeLogDump(log.message) }
    val lineCount = remember(message) { message.count { it == '\n' } + 1 }
    val foldable = lineCount > FOLD_OVER_LINES
    val text = remember(message, defaultColor, expanded, hintColor) {
        val shown = if (foldable && !expanded) message.lineSequence().take(FOLDED_LINES).joinToString("\n") else message
        val body = highlightLogMessage(log.timestamp, log.category, shown, defaultColor, withPrefix = false)
        val hint = when {
            !foldable -> null
            expanded -> context.getString(R.string.logs_collapse)
            else -> context.getString(R.string.logs_expand_more, lineCount - FOLDED_LINES)
        }
        if (hint == null) body else buildAnnotatedString {
            append(body)
            withStyle(SpanStyle(color = hintColor, fontStyle = FontStyle.Italic)) {
                append('\n')
                append(hint)
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val isError = log.level == "ERROR" || log.category == "ERROR"
    val isWarn = !isError && (log.level == "WARN" || log.level == "WARNING")
    val accent = if (isError) logCategoryColor("ERROR", defaultColor) else logCategoryColor(log.category, defaultColor)
    val wash = when {
        isError -> scheme.errorContainer.copy(alpha = 0.35f)
        isWarn -> scheme.tertiaryContainer.copy(alpha = 0.35f)
        else -> Color.Transparent
    }
    // Keep space for the message at large pinch or accessibility scales.
    val gutterScale = scale.coerceAtMost(1.35f)
    val size = (12 * scale).sp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .height(IntrinsicSize.Min)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(wash)
            .then(if (foldable) Modifier.clickable(onClick = onToggle) else Modifier.tvReadingStop())
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent.copy(alpha = 0.8f)))
        // The time and the source on one line, in front of the words, as a console prints
        // them: under each other they made every one-line entry two lines tall.
        Row(Modifier.padding(start = 6.dp, top = 3.dp)) {
            Text(
                log.timestamp.takeLast(8),
                fontFamily = FontFamily.Monospace,
                fontSize = (11 * gutterScale).sp,
                lineHeight = size * 1.35f,
                color = logTimeColor(defaultColor),
                maxLines = 1,
                softWrap = false
            )
            Text(
                logSourceTag(log.category),
                fontFamily = FontFamily.Monospace,
                fontSize = (10 * gutterScale).sp,
                lineHeight = size * 1.35f,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 5.dp).width((30 * gutterScale).dp)
            )
        }
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            fontSize = size,
            lineHeight = size * 1.35f,
            modifier = Modifier.weight(1f).padding(start = 2.dp, end = 4.dp, top = 3.dp, bottom = 3.dp)
        )
        if (repeats > 1) {
            Text(
                "×$repeats",
                fontFamily = FontFamily.Monospace,
                fontSize = (10 * gutterScale).sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSecondaryContainer,
                modifier = Modifier
                    .padding(top = 3.dp, end = 4.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(scheme.secondaryContainer)
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
    }
}

/** A source's short name beside a line's time: the chip's word, cut to what the column holds. */
private fun logSourceTag(category: String): String = when (category) {
    "NETBIRD" -> "NB"
    "LOGCAT" -> "LCAT"
    "OTHER" -> "OTH"
    "ERROR" -> "ERR"
    "" -> "—"
    else -> category.take(4)
}
