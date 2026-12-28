package dev.omalauncher.system

import android.content.Context
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.BuildConfig
import dev.omalauncher.storage.LauncherData
import java.time.LocalDate

/** Fork: one change of the launcher, as assets/fork-news.md tells it. */
data class NewsItem(
    val title: String,
    val about: String,
    /** From the launcher's author, not from the fork. */
    val author: Boolean,
)

data class NewsDay(
    val date: LocalDate,
    val items: List<NewsItem>,
)

/**
 * Fork: what's new in the launcher, for settings and the notification of an update. New is what the build before didn't
 * tell: its titles are kept, so nothing is missed when some builds were skipped.
 */
@MainThread
class ForkNews(
    context: Context,
    version: String = BuildConfig.VERSION_NAME,
    text: String = context.assetText(FILE),
) {
    private val prefs = LauncherData.prefs(context)

    val days = parse(text)

    /** The titles of what came with the last update that had something to tell. */
    private val freshTitles: Set<String>

    /** The launcher was updated since it last ran. */
    val updated: Boolean

    /** The page wasn't opened since. */
    var unseen by mutableStateOf(false)
        private set

    init {
        val was = prefs.getString(VERSION, null)
        updated = was != null && was != version
        val waiting = prefs.getBoolean(UNSEEN, false)
        val kept = prefs.getStringSet(FRESH, null).orEmpty()
        if (was == version) {
            freshTitles = kept
            unseen = waiting
        } else {
            val known = prefs.getStringSet(KNOWN, null)
            val all = days.flatMap { it.items }.mapTo(HashSet()) { it.title }
            // The first build with this page has nothing to compare with: its own day is what's new.
            val came = if (known == null) days.firstOrNull()?.items.orEmpty().mapTo(HashSet()) { it.title } else all - known
            freshTitles = if (waiting) came + (kept intersect all) else came
            unseen = freshTitles.isNotEmpty()
            prefs.edit {
                putString(VERSION, version)
                putStringSet(KNOWN, all)
                putStringSet(FRESH, freshTitles)
                putBoolean(UNSEEN, unseen)
            }
        }
    }

    val fresh: List<NewsItem> = days.flatMap { it.items }.filter { it.title in freshTitles }

    /** Without what's among the new ones. */
    val earlier: List<NewsDay> = days.map { day -> day.copy(items = day.items.filter { it.title !in freshTitles }) }.filter { it.items.isNotEmpty() }

    fun seen() {
        if (!unseen) return
        unseen = false
        prefs.edit { putBoolean(UNSEEN, false) }
    }

    companion object {
        const val FILE = "fork-news.md"
        private const val VERSION = "news_version"
        private const val KNOWN = "news_known"
        private const val FRESH = "news_fresh"
        private const val UNSEEN = "news_unseen"
        private const val AUTHOR = "автор: "
        private val ITEM = Regex("""\*\*(.+?)\.?\*\*\s*(.*)""")

        /** "## 2026-12-28", then "- **Title.** What it means", with "автор: " before the title of the author's own. A line that isn't so is left out; ForkNewsTest finds it. */
        fun parse(text: String): List<NewsDay> {
            val days = ArrayList<NewsDay>()
            for (line in text.lineSequence().map { it.trim() }) {
                if (line.startsWith("## ")) {
                    days += NewsDay(runCatching { LocalDate.parse(line.removePrefix("## ").trim()) }.getOrNull() ?: continue, emptyList())
                } else if (line.startsWith("- ")) {
                    val said = line.removePrefix("- ")
                    val (title, about) = ITEM.matchEntire(said.removePrefix(AUTHOR))?.destructured ?: continue
                    val day = days.removeLastOrNull() ?: continue
                    days += day.copy(items = day.items + NewsItem(title, about, said.startsWith(AUTHOR)))
                }
            }
            return days
        }
    }
}
