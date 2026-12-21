package io.github.bropines.birdsocks.ui

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.ui.theme.findActivity

internal fun televisionMode(uiMode: Int, leanback: Boolean, touch: Boolean): Boolean =
    uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION || (leanback && !touch)

internal fun tvSafeArea(width: Dp, height: Dp): PaddingValues =
    if (width <= 0.dp || height <= 0.dp) PaddingValues(horizontal = 48.dp, vertical = 27.dp)
    else PaddingValues(horizontal = minOf(48.dp, width * .075f), vertical = minOf(27.dp, height * .075f))

internal val LocalTvSafeArea = staticCompositionLocalOf { PaddingValues(0.dp) }
internal val LocalTelevision = staticCompositionLocalOf<Boolean?> { null }

/** Give the screen one initial focus request, after any more specific requests from its children. */
@Composable
internal fun TvFrame(content: @Composable () -> Unit) {
    if (LocalTelevision.current != null) {
        content()
        return
    }
    val view = LocalView.current
    val mode = LocalConfiguration.current.uiMode
    val preview = LocalInspectionMode.current
    val tv = remember(view, mode, preview) {
        if (preview) televisionMode(mode, false, true) else {
            val pm = view.context.packageManager
            televisionMode(mode, pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
                pm.hasSystemFeature("amazon.hardware.fire_tv"), pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN))
        }
    }
    CompositionLocalProvider(LocalTelevision provides tv) {
        if (!tv) {
            content()
            return@CompositionLocalProvider
        }
        val translucent = remember(view) {
            val attrs = view.context.findActivity()?.theme?.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsTranslucent))
            try { attrs?.getBoolean(0, false) == true } finally { attrs?.recycle() }
        }
        val size = LocalWindowInfo.current.containerSize
        val safe = with(LocalDensity.current) { tvSafeArea(size.width.toDp(), size.height.toDp()) }
        CompositionLocalProvider(
            LocalTvSafeArea provides safe,
            LocalRippleThemeConfiguration provides RippleDefaults.InsetFocusRingThemeConfiguration,
        ) {
            val entry = remember { WindowEntry() }
            val frame = if (translucent) Modifier else Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background).padding(safe)
            Box(
                frame.tvWindowEntered(entry).focusRequester(entry.requester).focusGroup(),
                propagateMinConstraints = true,
            ) { content() }
            TvWindowEntry(entry)
        }
    }
}

/** Only device-code links can finish on a different device. Never export a local PKCE callback. */
internal fun tvDeviceLogin(url: String, code: String): Boolean {
    if (code.isBlank() || url.toByteArray().size > 1024) return false
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null
}
