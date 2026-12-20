package dev.omalauncher.chat

import org.json.JSONArray
import org.json.JSONObject

/** Fork: something that takes room in the context, as Claude Code's own /context tells it. */
class ChatFill(
    val what: What,
    val tokens: Int,
    val parts: List<Part> = emptyList(),
) {
    enum class What { Talk, Skills, Rules, Connectors, Itself, Rest }

    class Part(
        val name: String,
        val tokens: Int,
        /** Where it can be read and made shorter. */
        val path: String? = null,
    )

    companion object {
        private val WHAT =
            mapOf(
                "messages" to What.Talk,
                "skills" to What.Skills,
                "memory_files" to What.Rules,
                "mcp_tools" to What.Connectors,
                "mcp_instructions" to What.Connectors,
                "system_prompt" to What.Itself,
                "system_tools" to What.Itself,
            )

        /** What takes the most first, of the answer to get_context_usage; nothing from an agent that doesn't tell. */
        fun of(answer: JSONObject): List<ChatFill> {
            val tokens = mutableMapOf<What, Int>()
            for (one in answer.optJSONArray("categories").all()) {
                // Free room, what's kept for compacting, and tools that are only read once they're looked for.
                if (one.optString("kind") != "used") continue
                tokens.merge(WHAT[one.optString("id")] ?: What.Rest, one.optInt("tokens"), Int::plus)
            }
            return tokens.filterValues { it > 0 }.map { (what, some) -> ChatFill(what, some, partsOf(what, answer)) }.sortedByDescending { it.tokens }
        }

        private fun partsOf(
            what: What,
            answer: JSONObject,
        ): List<Part> =
            when (what) {
                What.Skills -> answer.optJSONObject("skills")?.optJSONArray("skillFrontmatter").all().map { Part(it.optString("name"), it.optInt("tokens"), it.path()) }
                What.Rules -> answer.optJSONArray("memoryFiles").all().map { Part(it.optString("path").replaceFirst("/root/", "~/"), it.optInt("tokens"), it.path()) }
                What.Connectors ->
                    (answer.optJSONArray("mcpTools").all().filter { it.optBoolean("isLoaded") } + answer.optJSONArray("mcpInstructions").all())
                        .groupBy { it.optString("serverName").replace('_', ' ').removePrefix("claude ai ").removePrefix("claude.ai ") }
                        .map { (name, some) -> Part(ChatConnector.titleOf(name), some.sumOf { it.optInt("tokens") }) }
                else -> emptyList()
            }.filter { it.name.isNotEmpty() && it.tokens > 0 }.sortedByDescending { it.tokens }

        private fun JSONObject.path() = optString("path").takeIf { it.startsWith("/") }

        private fun JSONArray?.all() = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
    }
}
