package dev.omalauncher.chat

import androidx.compose.runtime.Immutable
import dev.omalauncher.voice.Act
import java.io.File

/** Fork: another Claude that was given a part of the work. */
@Immutable
data class ChatAgent(
    val about: String,
    /** Claude Code's, once it's known; its own record is under that name. */
    val id: String = "",
    val began: Long = 0,
    val ended: Long = 0,
    /** Null while it's at work, or when it was cut off. */
    val how: ChatEnded.How? = null,
    /** What it does now. */
    val act: Act? = null,
    val tools: Int = 0,
    /** Claude goes on meanwhile. */
    val behind: Boolean = false,
    /** Its report's beginning. */
    val said: String = "",
) {
    internal fun answered(
        text: String,
        failed: Boolean,
        at: Long,
    ): ChatAgent =
        when {
            text.startsWith(LAUNCHED) -> copy(behind = true, id = AGENT_ID.find(text)?.groupValues?.get(1) ?: id)
            how != null -> this
            !failed -> copy(ended = at, how = ChatEnded.How.Done, said = reportStart(text.substringAfter(FRAME, text).substringBefore("\nagentId: ").trimIndent()))
            else -> copy(ended = at, how = if (INTERRUPTED.any { text.startsWith(it) }) ChatEnded.How.Stopped else ChatEnded.How.Failed)
        }

    internal fun ended(
        with: ChatEnded,
        at: Long,
    ) = copy(ended = if (with.took > 0 && began > 0) began + with.took else at, how = with.how, tools = if (with.tools > 0) with.tools else tools, said = with.said.ifEmpty { said })

    private companion object {
        const val LAUNCHED = "Async agent launched"
        /** Claude Code's own words come before it. */
        const val FRAME = "The report follows:\n"
        val AGENT_ID = Regex("agentId: (\\w+)")
        val INTERRUPTED = listOf("[Request interrupted", "The user doesn't want")
    }
}

/** A heading says again what it was given to do. */
internal fun reportStart(text: String): String {
    val words = text.trim()
    val first = words.lineSequence().first().trim()
    val heading = first.startsWith("#") || first.startsWith("**") && first.endsWith("**") && first.length > 4 && "**" !in first.substring(2, first.length - 2)
    val rest = words.substringAfter('\n', "").trim()
    return plainStart(if (heading && rest.isNotEmpty()) rest else words, ChatEnded.SAID)
}

/** What an agent was told, did and said, from its own record. */
internal class ChatAgentWork(
    /** The latest first: a thought or a tool call, or words between them. */
    val did: List<Any>,
    /** Its last words, when nothing came after them. */
    val report: String?,
)

internal fun agentWork(
    file: File,
    stopped: String,
): ChatAgentWork {
    val items = ChatThread.ofAgent(file, stopped)
    val report = (items.lastOrNull() as? ChatItem.Reply)?.text?.trim()?.takeIf { it.isNotEmpty() }
    val did =
        (if (report != null) items.dropLast(1) else items).flatMap { item ->
            when (item) {
                is ChatItem.Tools -> item.steps.filter { it.act != null || it.detail.isNotBlank() }
                is ChatItem.Reply -> listOf(item.text.trim()).filter { it.isNotEmpty() }
                is ChatItem.Note -> listOf(item.text)
                else -> emptyList()
            }
        }
    return ChatAgentWork(did.asReversed(), report)
}
