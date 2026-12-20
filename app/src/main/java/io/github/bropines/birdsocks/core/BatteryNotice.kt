package io.github.bropines.birdsocks.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Checks whether Android explicitly restricted background work for BirdSocks
 * (ActivityManager.isBackgroundRestricted on Android 9+), which is more
 * accurate than generic Doze battery-optimization warnings.
 */
object BatteryNotice {
    fun isBackgroundRestricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        return runCatching { am.isBackgroundRestricted }.getOrDefault(false)
    }

    fun shouldShowBanner(context: Context): Boolean =
        isBackgroundRestricted(context) && !GlobalSettings.isBatteryNoticeDismissed(context)

    fun dismiss(context: Context) {
        GlobalSettings.setBatteryNoticeDismissed(context, true)
    }
}
