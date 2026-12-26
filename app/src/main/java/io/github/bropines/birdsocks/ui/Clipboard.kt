package io.github.bropines.birdsocks.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import io.github.bropines.birdsocks.R

/**
 * Puts [text] on the clipboard under [label] and says so with [confirmation] in a toast
 * (a long one when [longToast]). Call it on the main thread.
 *
 * A clip goes to the system through a binder transaction, and a large one can still be
 * refused with an exception: that is an error toast and false, never a crash.
 */
fun copyToClipboard(
    context: Context,
    label: String,
    text: String,
    confirmation: String,
    longToast: Boolean = false,
    sensitive: Boolean = false,
): Boolean = try {
    if (sensitive) SensitiveClipboard.copy(context, label, text, sensitive = true)
    else (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, confirmation, if (longToast) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    true
} catch (e: Exception) {
    Toast.makeText(
        context,
        context.getString(R.string.error_generic, if (sensitive) e.javaClass.simpleName else e.message),
        Toast.LENGTH_LONG
    ).show()
    false
}

/**
 * Copies text to the system clipboard, marking credentials, passwords, tokens
 * and links containing userinfo as sensitive on Android 13+ so keyboard
 * previews and clipboard overlays hide them.
 */
object SensitiveClipboard {
    fun copy(context: Context, label: String, text: String, sensitive: Boolean = looksSensitive(text)) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply {
                val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE
                else "android.content.extra.IS_SENSITIVE"
                putBoolean(key, true)
            }
        }
        cm.setPrimaryClip(clip)
    }

    fun looksSensitive(text: String): Boolean =
        text.contains("://") && text.substringAfter("://").substringBefore('/').contains('@')
}
