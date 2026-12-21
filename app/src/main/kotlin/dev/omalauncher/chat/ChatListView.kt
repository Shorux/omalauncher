package dev.omalauncher.chat

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fork: how the list of chats is laid out, as the user chose it, kept across launches: by time, as it was, or by projects
 * (a chat's folder, on this phone or another computer), as Orca's history groups sessions. The pinned ones are above
 * either; the projects keep the order the user gave them, until then the latest first.
 */
class ChatListView(
    private val prefs: SharedPreferences,
) {
    var byProjects by mutableStateOf(prefs.getString(ORDER, null) == PROJECTS)
        private set

    var unreadOnly by mutableStateOf(prefs.getBoolean(UNREAD_ONLY, false))
        private set

    /** Null: all of them. */
    var who by mutableStateOf(prefs.getString(WHO, null)?.let { name -> ChatWho.entries.firstOrNull { it.name == name } })
        private set

    /** Where the chats shown are: null, all; "", this phone; else a computer, by its ssh. */
    var where by mutableStateOf(prefs.getString(WHERE, null))
        private set

    fun where(where: String?) {
        this.where = where
        prefs.edit { if (where == null) remove(WHERE) else putString(WHERE, where) }
    }

    /** Projects shown by their header alone. */
    var folded by mutableStateOf(prefs.getStringSet(FOLDED, null)?.toSet().orEmpty())
        private set

    /** Projects on top of their own screen, the last pinned at the end. */
    var pinned by mutableStateOf(read(prefs.getString(PROJECT_PINS, null)))
        private set

    fun pin(
        project: String,
        on: Boolean,
    ) {
        pinned = if (on) (pinned + project).distinct() else pinned - project
        prefs.edit { putString(PROJECT_PINS, JSONArray(pinned).toString()) }
    }

    /** As the user put them; empty until one was moved. */
    var order by mutableStateOf(read(prefs.getString(PROJECT_ORDER, null)))
        private set

    /** Folders by the names the user gave them, a computer's too; the rest by their path. */
    var names by mutableStateOf(readNames(prefs.getString(NAMES, null)))
        private set

    /** An empty name gives it its path's name back. */
    fun rename(
        folder: String,
        name: String,
    ) {
        val kept = name.trim().take(NAME_MAX)
        names = if (kept.isEmpty()) names - folder else names + (folder to kept)
        prefs.edit { putString(NAMES, JSONObject(names).toString()) }
    }

    /** Anything that leaves chats out of sight, which the list's button then shows. */
    val filters get() = unreadOnly || who != null

    fun byProjects(on: Boolean) {
        byProjects = on
        prefs.edit { putString(ORDER, if (on) PROJECTS else TIME) }
    }

    fun unreadOnly(on: Boolean) {
        unreadOnly = on
        prefs.edit { putBoolean(UNREAD_ONLY, on) }
    }

    fun who(who: ChatWho?) {
        this.who = who
        prefs.edit { if (who == null) remove(WHO) else putString(WHO, who.name) }
    }

    fun fold(
        project: String,
        on: Boolean,
    ) = foldAll(if (on) folded + project else folded - project)

    fun foldAll(projects: Set<String>) {
        folded = projects
        prefs.edit { putStringSet(FOLDED, projects) }
    }

    /** [projects] with the time of each one's latest chat, in the order they're shown. */
    fun sorted(projects: Map<String, Long>): List<String> = sorted(projects, order)

    /** [project] goes [by] places down, or up when it's less than nothing, among [projects] as they're shown now. */
    fun move(
        projects: Map<String, Long>,
        project: String,
        by: Int,
    ) {
        val now = sorted(projects).toMutableList()
        val at = now.indexOf(project).takeIf { it >= 0 } ?: return
        val to = (at + by).coerceIn(0, now.size - 1)
        if (to == at) return
        now.add(to, now.removeAt(at))
        // Those not here now (gone, or not read yet) keep their places after.
        keep(now + order.filter { it !in now })
    }

    fun toTop(
        projects: Map<String, Long>,
        project: String,
    ) = move(projects, project, -sorted(projects).indexOf(project))

    /** As the order sheet has them after a drag. */
    fun keep(projects: List<String>) {
        order = projects.distinct()
        prefs.edit { putString(PROJECT_ORDER, JSONArray(order).toString()) }
    }

    companion object {
        const val ORDER = "listOrder"
        const val TIME = "time"
        const val PROJECTS = "projects"
        const val UNREAD_ONLY = "listUnreadOnly"
        const val WHO = "listWho"
        const val FOLDED = "listFolded"
        const val PROJECT_ORDER = "listProjectOrder"
        const val PROJECT_PINS = "listProjectPins"
        const val NAMES = "listFolderNames"
        const val WHERE = "listWhere"
        const val NAME_MAX = 60

        /** In a project, as many chats are shown before «more». */
        const val SHOWN = 5

        /**
         * Until one was moved, the latest first; then as the user put them, and one that's new since on top. One not in the order
         * that's older than all in it (an old one of another computer's, brought when asked) goes after them, not over them all.
         */
        fun sorted(
            projects: Map<String, Long>,
            order: List<String>,
        ): List<String> {
            val latest = projects.keys.sortedByDescending { projects.getValue(it) }
            if (order.isEmpty()) return latest
            val kept = order.filter { it in projects }
            val newest = kept.maxOfOrNull { projects.getValue(it) } ?: Long.MIN_VALUE
            val (fresh, old) = latest.filter { it !in order }.partition { projects.getValue(it) > newest }
            return fresh + kept + old
        }

        private fun readNames(json: String?): Map<String, String> = runCatching { JSONObject(json ?: return emptyMap()).let { o -> o.keys().asSequence().associateWith(o::getString) } }.getOrDefault(emptyMap())

        private fun read(json: String?): List<String> = runCatching { JSONArray(json ?: return emptyList()).let { a -> List(a.length(), a::getString) } }.getOrDefault(emptyList())
    }
}
