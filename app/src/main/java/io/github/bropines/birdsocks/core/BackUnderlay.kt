package io.github.bropines.birdsocks.core

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import io.github.bropines.birdsocks.R

/**
 * Keeps secondary page windows translucent on Android 13+ when the system
 * itself does not animate predictive back (e.g. HyperOS with
 * `enable_back_animation = 0`), so [PredictiveBackContainer] can slide the page
 * off over the real previous screen. On devices where the system already
 * animates back, switches the window back to opaque so the platform transition
 * runs normally.
 */
object BackUnderlay {

    fun watch(app: Application) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !systemAnimatesBack(app)) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (isPage(activity)) {
                    runCatching { activity.setTranslucent(false) }
                }
            }

            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    fun showsThrough(activity: Activity?): Boolean =
        activity != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            isPage(activity) &&
            !systemAnimatesBack(activity)

    private fun isPage(activity: Activity): Boolean = runCatching {
        activity.packageManager.getActivityInfo(activity.componentName, 0).themeResource ==
            R.style.Theme_Tailscaled_Page
    }.getOrDefault(false)
}
