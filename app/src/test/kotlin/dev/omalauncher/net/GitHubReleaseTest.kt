package dev.omalauncher.net

import dev.omalauncher.net.GitHubRelease.Companion.compareVersions
import dev.omalauncher.net.GitHubRelease.Companion.newerRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseTest {
    private fun release(
        tag: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
    ) = """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"html_url":"https://github.com/x/releases/tag/$tag"}"""

    private fun releases(vararg r: String) = r.joinToString(",", "[", "]")

    @Test fun findsTheNewestNewerRelease() {
        val json = releases(release("v1.4.0"), release("v1.6.0"), release("v1.5.0"))
        assertEquals("1.6.0" to "https://github.com/x/releases/tag/v1.6.0", newerRelease(json, "1.4.0"))
    }

    @Test fun nothingWhenUpToDateOrAhead() {
        val json = releases(release("v1.4.0"), release("v1.3.0"))
        assertNull(newerRelease(json, "1.4.0"))
        assertNull(newerRelease(json, "1.5.0"))
    }

    @Test fun skipsDraftsPrereleasesAndOtherTags() {
        val json = releases(release("v2.0.0", draft = true), release("v1.9.0", prerelease = true), release("mesa-zink-26.2.4"), release("omaracle-v1.0.0"), release("v1.4.0"))
        assertNull(newerRelease(json, "1.4.0"))
    }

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

    @Test fun comparesVersionPartsAsNumbers() {
        assertTrue(compareVersions("1.10.0", "1.9.2") > 0)
        assertTrue(compareVersions("0.20.0", "1.0.0") < 0)
        assertEquals(0, compareVersions("1.4", "1.4.0"))
    }
}
