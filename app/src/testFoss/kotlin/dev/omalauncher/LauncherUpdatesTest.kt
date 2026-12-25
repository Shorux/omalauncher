package dev.omalauncher

import dev.omalauncher.LauncherUpdates.Companion.newerRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fork: where an update is installed from. */
class LauncherUpdatesTest {
    @Test fun findsTheReleasesApk() {
        val json =
            """[{"tag_name":"v1.6.0.2","assets":[{"name":"notes.txt","browser_download_url":"https://x/notes.txt","size":3},""" +
                """{"name":"a.apk","browser_download_url":"https://x/a.apk","size":22,"digest":"sha256:ab"}]},{"tag_name":"v1.6.0.1","assets":[]}]"""
        assertEquals(Apk("https://x/a.apk", 22, "ab"), ApkInstall.apkOf(json, "1.6.0.2"))
        assertNull(ApkInstall.apkOf(json, "1.6.0.1"))
        assertNull(ApkInstall.apkOf(json, "1.5.0"))
    }

    @Test fun readsTheNewestReleaseOffTheSite() {
        val json = LauncherUpdates.latestRelease("https://github.com/x/y/releases/tag/v1.6.0.2")!!
        assertEquals("1.6.0.2" to "https://github.com/x/y/releases/tag/v1.6.0.2", newerRelease(json, "1.6.0.1"))
        assertEquals(Apk("https://github.com/x/y/releases/download/v1.6.0.2/omalauncher-plus-1.6.0.2.apk", 0, null), ApkInstall.apkOf(json, "1.6.0.2"))
        assertNull(LauncherUpdates.latestRelease("https://github.com/x/y/releases"))
        assertNull(LauncherUpdates.latestRelease(""))
    }
}
