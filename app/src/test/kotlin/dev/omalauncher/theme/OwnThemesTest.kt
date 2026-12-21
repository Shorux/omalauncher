package dev.omalauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OwnThemesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val builtIn by lazy { File(tmp.root, "omarchy/themes") }
    private val dirs by lazy { ThemeDirs(builtIn, File(tmp.root, "user"), File(tmp.root, "backgrounds")) }

    private fun put() = OwnThemes.put(builtIn) { File("src/main/assets/themes/$it.toml").readText() }

    @Test fun theyAreThemesLikeTheOthers() {
        put()
        assertEquals(OwnThemes.names, dirs.scan().map { it.name })
        assertFalse(dirs.load("claude")!!.isLight)
        assertTrue(dirs.load("claude-light")!!.isLight)
        assertTrue(LightPair.has("claude", OwnThemes.names))
    }

    @Test fun theyComeBackAfterARelease() {
        put()
        builtIn.deleteRecursively()
        put()
        assertEquals(2, dirs.scan().size)
    }

    @Test fun aNewVersionsColorsReplaceTheOld() {
        File(builtIn, "claude/colors.toml").apply { parentFile.mkdirs() }.writeText("background = \"#000000\"\nforeground = \"#ffffff\"\n")
        put()
        assertEquals("#181818", dirs.load("claude")!!.colors["background"])
    }

    @Test fun aReleaseDoesntMakeOneTheUsers() {
        put()
        keepDroppedTheme(builtIn, File(tmp.root, "new"), dirs.user, "claude")
        assertFalse(File(dirs.user, "claude").exists())
    }
}
