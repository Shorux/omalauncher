package dev.omalauncher.chat

import androidx.compose.runtime.Immutable
import dev.omalauncher.voice.Act
import org.json.JSONObject

/**
 * Fork: the plan Claude keeps while it works, as the Claude app shows it over its work: what's done, what it's at,
 * what's ahead. Made by the Claude app's update_plan (in chats from another computer) and by TodoWrite (Claude Code's,
 * and Codex's plan as told by codex-chat.py). Its step's detail is the plan, a line each, so it reads well opened too;
 * the app's later calls only say what moved ("advance: true", "done: 2, 3", "start: 4", its items counted from 1).
 */
object ChatChecklist {
    enum class State { Done, Now, Next }

    @Immutable
    data class Line(
        val state: State,
        val text: String,
        /** Claude Code's number of it, for TaskUpdate. */
        val id: String = "",
    )

    private val TASK = Regex("#(\\d+)")

    private const val DONE = "✓ "
    private const val NOW = "▸ "
    private const val NEXT = "○ "

    fun isPlan(name: String) = name == "TodoWrite" || name.startsWith("mcp__") && name.endsWith("__update_plan")

    fun detail(
        name: String,
        input: JSONObject,
    ): String? {
        if (!isPlan(name)) return null
        val items = (input.optJSONArray("items") ?: input.optJSONArray("todos")) ?: return null
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }.joinToString("\n") { item ->
            val mark =
                when (item.optString("status")) {
                    "completed", "done" -> DONE
                    "in_progress" -> NOW
                    else -> NEXT
                }
            mark + item.optString("content").ifBlank { item.optString("step") }.trim().replace('\n', ' ')
        }
    }

    /** The plan as these steps leave it, going on from [from]; null if there's none. */
    fun of(
        steps: Sequence<ChatStep>,
        from: List<Line>? = null,
    ): List<Line>? {
        var plan: MutableList<Line>? = from?.toMutableList()
        for (step in steps) {
            if (step.act?.verb != Act.Verb.Plan || step.failed) continue
            val lines = step.detail.lines().filter { it.isNotBlank() }
            // Of what's said only the keys that aren't under another one (readable() indents those).
            val said = lines.filter { !it.startsWith(" ") && ':' in it }.associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
            when {
                lines.isEmpty() -> continue
                lines.all { it.startsWith(DONE) || it.startsWith(NOW) || it.startsWith(NEXT) } ->
                    plan = lines.mapTo(ArrayList()) { Line(if (it.startsWith(DONE)) State.Done else if (it.startsWith(NOW)) State.Now else State.Next, it.drop(2)) }
                // Claude Code's tasks (CLAUDE_CODE_ENABLE_TODO_TOOLS): TaskCreate gives one a number ("Task #3 created"), TaskUpdate moves it.
                "subject" in said && "taskId" !in said -> {
                    val all = plan ?: ArrayList<Line>().also { plan = it }
                    val id = step.result?.let { TASK.find(it)?.groupValues?.get(1) } ?: (all.size + 1).toString()
                    all += Line(State.Next, said.getValue("subject"), id)
                }
                "taskId" in said && plan != null -> {
                    val all = plan!!
                    val n = all.indexOfFirst { it.id == said["taskId"] }
                    if (n < 0) continue
                    when (said["status"]) {
                        "deleted" -> all.removeAt(n)
                        "completed" -> all[n] = all[n].copy(state = State.Done)
                        "in_progress" -> all[n] = all[n].copy(state = State.Now)
                        "pending" -> all[n] = all[n].copy(state = State.Next)
                    }
                    said["subject"]?.takeIf { it.isNotEmpty() && n < all.size && all[n].id == said["taskId"] }?.let { all[n] = all[n].copy(text = it) }
                }
                plan != null -> moved(plan!!, lines)
            }
        }
        return plan?.takeIf { it.isNotEmpty() }
    }

    private fun moved(
        plan: MutableList<Line>,
        said: List<String>,
    ) {
        fun set(
            n: Int,
            state: State,
        ) {
            if (n in plan.indices) plan[n] = plan[n].copy(state = state)
        }
        for (line in said) {
            val key = line.substringBefore(':').trim()
            val value = line.substringAfter(':', "").trim()
            when (key) {
                "advance" ->
                    if (value == "true") {
                        val now = plan.indexOfFirst { it.state == State.Now }
                        if (now >= 0) set(now, State.Done)
                        set(plan.indexOfFirst { it.state == State.Next }, State.Now)
                    }
                "done" -> value.split(',').mapNotNull { it.trim().toIntOrNull() }.forEach { set(it - 1, State.Done) }
                "start" -> value.toIntOrNull()?.let { set(it - 1, State.Now) }
            }
        }
    }
}
