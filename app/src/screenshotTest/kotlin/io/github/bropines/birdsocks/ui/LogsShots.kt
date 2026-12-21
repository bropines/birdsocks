package io.github.bropines.birdsocks.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest

private val demoLogs = buildList {
    fun line(second: Int, source: String, message: String, level: String = "INFO") {
        add(LogEntry(second * 1000L, "16:04:$second", level, source, message))
    }
    line(10, "CORE", "Starting BirdSocks")
    line(11, "CORE", "SOCKS5 listening on 127.0.0.1:48125")
    line(12, "NETBIRD", "Management connected")
    line(13, "NETBIRD", "Signal connected")
    line(14, "NETBIRD", "Peer connected ip=100.80.0.7 direct=true")
    for (second in 15..19) line(second, "NETBIRD", "Received keepalive")
    line(20, "CORE", "Default network changed")
    line(21, "NETBIRD", "Relay unavailable, retrying", "WARN")
    line(22, "NETBIRD", "DNS lookup failed upstream=192.0.2.1:53", "ERROR")
    line(23, "NETBIRD", "Network restored")
    line(24, "NETBIRD", "Peer status\\nconnected=true\\nrelay=false\\nlatency=15ms\\nactive=true\\nrx=256\\ntx=512")
    line(25, "CORE", "SOCKS5 check successful")
}

@PreviewTest
@Preview(name = "ru", device = "spec:width=411dp,height=891dp,dpi=420", locale = "ru")
@Preview(name = "en", device = "spec:width=360dp,height=780dp,dpi=420", locale = "en")
@Composable
fun LogsPhone() = Showcase(DemoNet.data.copy(logs = demoLogs)) { LogsScreen(onBack = {}) }

@PreviewTest
@Preview(name = "en", device = "spec:width=1280dp,height=800dp,dpi=240", locale = "en")
@Composable
fun LogsTablet() = Showcase(DemoNet.data.copy(logs = demoLogs), light = true) { LogsScreen(onBack = {}) }
