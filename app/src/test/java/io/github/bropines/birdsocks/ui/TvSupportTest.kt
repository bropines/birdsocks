package io.github.bropines.birdsocks.ui

import android.content.res.Configuration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class TvSupportTest {
    @Test fun recognizesTelevisionAndTouchlessLeanbackButLeavesTouchDevicesAlone() {
        val tv = Configuration.UI_MODE_TYPE_TELEVISION or Configuration.UI_MODE_NIGHT_YES
        assertTrue(televisionMode(tv, leanback = false, touch = true))
        assertTrue(televisionMode(Configuration.UI_MODE_TYPE_NORMAL, leanback = true, touch = false))
        assertFalse(televisionMode(Configuration.UI_MODE_TYPE_NORMAL, leanback = true, touch = true))
        assertFalse(televisionMode(Configuration.UI_MODE_TYPE_NORMAL, leanback = false, touch = false))
    }

    @Test fun safeAreaScalesDownAndDoesNotGrowWithResolution() {
        val hd = tvSafeArea(960.dp, 540.dp)
        assertEquals(48.dp, hd.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(27.dp, hd.calculateTopPadding())
        assertEquals(hd, tvSafeArea(1920.dp, 1080.dp))
        assertEquals(hd, tvSafeArea(0.dp, 0.dp))
        val small = tvSafeArea(400.dp, 240.dp)
        assertEquals(30f, small.calculateLeftPadding(LayoutDirection.Ltr).value, .001f)
        assertEquals(18f, small.calculateTopPadding().value, .001f)
    }

    @Test fun onlyHttpsDeviceCodeFlowsCanMoveToAnotherScreen() {
        assertTrue(tvDeviceLogin("https://id.example/device?code=ABCD", "ABCD"))
        assertFalse(tvDeviceLogin("https://id.example/auth?redirect_uri=localhost", ""))
        assertFalse(tvDeviceLogin("https://foo:password@id.example/", "ABCD"))
        assertFalse(tvDeviceLogin("http://id.example/", "ABCD"))
        assertFalse(tvDeviceLogin("custom:auth", "ABCD"))
        assertFalse(tvDeviceLogin("https://id.example/" + "x".repeat(1024), "ABCD"))
    }

    @Test fun everyLauncherAliasIsATvEntryAndOnlyOneIsEnabled() {
        val root = listOf(File("src/main"), File("app/src/main")).first { it.resolve("AndroidManifest.xml").isFile }
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(root.resolve("AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("@drawable/tv_banner", application.getAttribute("android:banner"))
        assertTrue(root.resolve("res/drawable/tv_banner.xml").isFile)
        val filters = manifest.getElementsByTagName("intent-filter")
        var enabled = 0
        repeat(filters.length) { index ->
            val filter = filters.item(index) as Element
            val categories = filter.getElementsByTagName("category")
            val names = (0 until categories.length).map { (categories.item(it) as Element).getAttribute("android:name") }
            val launcher = "android.intent.category.LAUNCHER" in names
            assertEquals(launcher, "android.intent.category.LEANBACK_LAUNCHER" in names)
            if (launcher) {
                val alias = filter.parentNode as Element
                assertEquals("activity-alias", alias.tagName)
                if (alias.getAttribute("android:enabled") != "false") enabled++
            }
        }
        assertEquals(1, enabled)
    }
}
