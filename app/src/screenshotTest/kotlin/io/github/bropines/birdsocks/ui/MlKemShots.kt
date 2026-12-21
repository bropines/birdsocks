package io.github.bropines.birdsocks.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import io.github.bropines.birdsocks.models.*
import io.github.bropines.birdsocks.ui.settings.MlKemSettings
import io.github.bropines.birdsocks.ui.settings.SettingsEnv

@PreviewTest
@Preview(name = "ru", device = "spec:width=360dp,height=820dp,dpi=420", locale = "ru", fontScale = 1.15f)
@Preview(name = "en", device = "spec:width=412dp,height=860dp,dpi=420", locale = "en")
@Composable
fun MlKemProfile() = Showcase {
    KeyExchangePreview(
        NbConfig(pqMlkemEnabled = true),
        NbLocalPeer(pubKey = "sample", mlkemEnabled = true, mlkemStrict = true)
    )
}

@PreviewTest
@Preview(name = "ru", device = "spec:width=412dp,height=915dp,dpi=420", locale = "ru")
@Preview(name = "en", device = "spec:width=360dp,height=820dp,dpi=420", locale = "en")
@Composable
fun RosenpassStrictProfile() = Showcase(light = true) {
    KeyExchangePreview(
        NbConfig(rosenpassEnabled = true, rosenpassPermissive = false),
        NbLocalPeer(pubKey = "example", rosenpassEnabled = true, rosenpassPermissive = false)
    )
}

@PreviewTest
@Preview(name = "ru", device = "spec:width=412dp,height=915dp,dpi=420", locale = "ru")
@Composable
fun ConflictingKeyExchangeProfile() = Showcase {
    KeyExchangePreview(
        NbConfig(rosenpassEnabled = true, pqMlkemEnabled = true),
        NbLocalPeer(pubKey = "example", mlkemEnabled = true)
    )
}

@Composable
private fun KeyExchangePreview(config: NbConfig, local: NbLocalPeer) {
    val status = NbStatus("Connected", NbFullStatus(localPeerState = local))
    Surface {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            MlKemSettings(SettingsEnv(true, status, "default", config, {}, {}))
        }
    }
}

@PreviewTest
@Preview(name = "ja", device = "spec:width=360dp,height=1580dp,dpi=420", locale = "ja", fontScale = 1.15f)
@Preview(name = "ru", device = "spec:width=360dp,height=1580dp,dpi=420", locale = "ru", fontScale = 1.15f)
@Preview(name = "en", device = "spec:width=412dp,height=1300dp,dpi=420", locale = "en")
@Composable
fun GuardedRosenpassProfile() = Showcase {
    KeyExchangePreview(
        NbConfig(rosenpassEnabled = true, rosenpassGuard = true),
        NbLocalPeer(pubKey = "example", rosenpassEnabled = true, rosenpassGuard = true)
    )
}

@PreviewTest
@Preview(name = "ru", device = "spec:width=360dp,height=540dp,dpi=420", locale = "ru", fontScale = 1.15f)
@Preview(name = "en", device = "spec:width=412dp,height=480dp,dpi=420", locale = "en")
@Composable
fun GuardedRosenpassPeers() = Showcase(light = true) {
    val local = NbLocalPeer(pubKey = "example", rosenpassEnabled = true, rosenpassGuard = true)
    val waiting = NbPeer(ip = "100.80.1.1", fqdn = "laptop.example", connStatus = "Connected",
        rosenpassStage = "installed", rosenpassInstalledMs = 2000)
    val ready = waiting.copy(ip = "100.80.1.2", fqdn = "office.example", rosenpassReady = true,
        rosenpassStage = "confirmed", rosenpassConfirmedMs = 2100)
    val rotating = waiting.copy(ip = "100.80.1.3", fqdn = "gateway.example", rosenpassReady = true,
        rosenpassConfirmedMs = 1800)
    Surface {
        Column(Modifier.fillMaxSize()) {
            for (peer in listOf(waiting, ready, rotating)) PeerItem(peer, 3000L, local) {}
        }
    }
}
