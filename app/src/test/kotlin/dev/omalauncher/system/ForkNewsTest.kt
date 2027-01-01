package dev.omalauncher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class ForkNewsTest {
    @Test fun readsDaysAndWhoseEachIs() {
        val days = ForkNews.parse("## 2026-12-28\n- **Ours.** What it does.\n- автор: **Theirs.** More.\n\n## 2026-12-01\n- **Alone.**\n")
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2026, 12, 1)), days.map { it.date })
        assertEquals(listOf(NewsItem("Ours", "What it does.", false), NewsItem("Theirs", "More.", true)), days[0].items)
        assertEquals(listOf(NewsItem("Alone", "", false)), days[1].items)
    }

    /** What's new is told apart by its title, and the newest day comes first. */
    @Test fun theFileItselfIsInOrder() {
        val text = File("src/main/assets/${ForkNews.FILE}").readText()
        val days = ForkNews.parse(text)
        assertEquals(text.lines().count { it.startsWith("## ") }, days.size)
        assertEquals("a line without **a title**", text.lines().count { it.isNotBlank() && !it.startsWith("## ") }, days.sumOf { it.items.size })
        assertTrue(days.isNotEmpty() && days.all { it.items.isNotEmpty() })
        assertEquals(days.map { it.date }.distinct().sortedDescending(), days.map { it.date })
        val titles = days.flatMap { it.items }.map { it.title }
        assertEquals(titles.distinct(), titles)
    }
}
