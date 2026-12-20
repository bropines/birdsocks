package io.github.bropines.birdsocks.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * Copies text to the system clipboard, marking credentials, passwords, tokens
 * and links containing userinfo as sensitive on Android 13+ so keyboard
 * previews and clipboard overlays hide them.
 */
object SensitiveClipboard {
    fun copy(context: Context, label: String, text: String, sensitive: Boolean = looksSensitive(text)) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
    }

    fun looksSensitive(text: String): Boolean =
        text.contains("://") && text.substringAfter("://").substringBefore('/').contains('@')
}
