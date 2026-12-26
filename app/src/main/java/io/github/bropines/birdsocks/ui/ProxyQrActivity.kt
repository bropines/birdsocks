package io.github.bropines.birdsocks.ui

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.admin.QrCodeImage
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.wrapContextWithLocale
import io.github.bropines.birdsocks.ui.theme.BirdSocksTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Displays the SOCKS5 proxy QR code launched from [ProxyInfoWidget].
 * Credentials are read from [GlobalSettings] at runtime (never passed in Intent extras or stored
 * in widget state). Protected with FLAG_SECURE and closes automatically on ON_PAUSE.
 */
class ProxyQrActivity : ComponentActivity() {

    companion object {
        const val EXTRA_MODE = "proxy_qr_mode"
        const val EXTRA_EXPECTED_IP = "proxy_qr_expected_ip"
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val modeName = intent?.getStringExtra(EXTRA_MODE)
        val mode = runCatching { ProxyWidgetMode.valueOf(modeName.orEmpty()) }.getOrDefault(ProxyWidgetMode.LOCAL)
        val expectedIp = intent?.getStringExtra(EXTRA_EXPECTED_IP).orEmpty()

        setContent {
            BirdSocksTheme {
                ProxyQrScreen(
                    mode = mode,
                    expectedIp = expectedIp,
                    onClose = { finish() }
                )
            }
        }
    }
}

@Composable
private fun ProxyQrScreen(
    mode: ProxyWidgetMode,
    expectedIp: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val listenAddress = remember { GlobalSettings.getSocksAddress(context) }
    val user = remember { GlobalSettings.getSocksUser(context) }
    val password = remember { GlobalSettings.getSocksPass(context) }
    val hasCredentials = user.isNotBlank() && password.isNotBlank()
    val local = mode == ProxyWidgetMode.LOCAL

    var revealed by remember { mutableStateOf(!hasCredentials) }
    var verifiedEndpoint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(mode, expectedIp, revealed) {
        if (!local && !GlobalSettings.isSocksLanShared(context)) {
            Toast.makeText(context, R.string.widget_proxy_lan_unavailable, Toast.LENGTH_SHORT).show()
            onClose()
            return@LaunchedEffect
        }
        val currentLan = if (local) null else withContext(Dispatchers.IO) { NetAddr.lanIpv4() }
        if (!local) {
            if (currentLan.isNullOrBlank()) {
                Toast.makeText(context, R.string.widget_proxy_lan_unavailable, Toast.LENGTH_SHORT).show()
                onClose()
                return@LaunchedEffect
            }
            if (expectedIp.isNotEmpty() && currentLan != expectedIp) {
                Toast.makeText(context, R.string.proxy_lan_changed, Toast.LENGTH_SHORT).show()
                onClose()
                return@LaunchedEffect
            }
        }
        val (ip, port) = resolveProxyInfo(listenAddress, mode, currentLan)
        if (ip.isEmpty() || port.isEmpty()) {
            Toast.makeText(context, R.string.widget_proxy_lan_unavailable, Toast.LENGTH_SHORT).show()
            onClose()
            return@LaunchedEffect
        }
        verifiedEndpoint = "${copyUriHost(ip)}:$port"
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { onClose() }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.proxy_qr_title),
                subtitle = verifiedEndpoint.orEmpty().ifEmpty { null },
                onBack = onClose,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (local) {
                Text(
                    text = stringResource(R.string.proxy_qr_local),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (hasCredentials) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.proxy_qr_credentials),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            val endpoint = verifiedEndpoint
            if (revealed && endpoint != null) {
                val payload = remember(endpoint, user, password) { proxyQrPayload(endpoint, user, password) }
                if (payload != null) {
                    QrCodeImage(
                        text = payload,
                        contentDescription = stringResource(R.string.proxy_qr_title),
                        modifier = Modifier.fillMaxWidth(0.85f)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.proxy_qr_too_long),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            if (!revealed) {
                Button(
                    onClick = { revealed = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(stringResource(R.string.proxy_qr_show))
                }
            }
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_close))
            }
        }
    }
}
