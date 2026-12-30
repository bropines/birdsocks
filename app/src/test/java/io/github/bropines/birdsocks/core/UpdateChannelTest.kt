package io.github.bropines.birdsocks.core

import android.app.Application
import android.os.Build
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [24, 35])
class UpdateChannelTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Suppress("DEPRECATION")
    private fun installedBy(installer: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            shadowOf(app.packageManager).setInstallSourceInfo(app.packageName, installer, installer)
        } else {
            app.packageManager.setInstallerPackageName(app.packageName, installer)
        }
        assertEquals(installer, UpdateChannel.installer(app))
    }

    @Test fun noInstallerKeepsManualUpdatesButDoesNotContactGitHubOnLaunch() {
        assertTrue(UpdateChannel.selfUpdate(app))
        assertFalse(GlobalSettings.isUpdateCheckOnLaunch(app))
    }

    @Test fun fileManagerInstallRequiresOptInAndHonoursOptOut() {
        installedBy("example.filemanager")
        assertFalse(GlobalSettings.isUpdateCheckOnLaunch(app))
        GlobalSettings.setUpdateCheckOnLaunch(app, true)
        assertTrue(GlobalSettings.isUpdateCheckOnLaunch(app))
        GlobalSettings.setUpdateCheckOnLaunch(app, false)
        assertFalse(GlobalSettings.isUpdateCheckOnLaunch(app))
        assertTrue(UpdateChannel.selfUpdate(app))
    }

    @Test fun storesDisableUpdaterEvenWithSavedOptIn() = runBlocking {
        GlobalSettings.setUpdateCheckOnLaunch(app, true)
        for (installer in listOf("org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify")) {
            installedBy(installer)
            assertFalse(UpdateChannel.selfUpdate(app))
            assertFalse(GlobalSettings.isUpdateCheckOnLaunch(app))
            assertEquals(Updater.State.Idle, Updater.check(app))
            assertFalse(Updater.canInstallPackages(app))
        }
    }
}
