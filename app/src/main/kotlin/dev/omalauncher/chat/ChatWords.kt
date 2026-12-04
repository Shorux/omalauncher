package dev.omalauncher.chat

import android.content.Context
import dev.omalauncher.R
import dev.omalauncher.voice.Act

// Fork: what Claude does and made, for the chat and its notifications alike.

/** What a step does, in the user's words. */
internal fun stepWords(
    context: Context,
    act: Act,
): String {
    ChatConnector.of(act.what)?.let { connector ->
        val does =
            when (connector.does) {
                ChatConnector.Does.Find -> context.getString(R.string.chat_does_find)
                ChatConnector.Does.Look -> context.getString(R.string.chat_does_look)
                ChatConnector.Does.Create -> context.getString(R.string.chat_does_create)
                ChatConnector.Does.Save -> context.getString(R.string.chat_does_save)
                ChatConnector.Does.Edit -> context.getString(R.string.chat_does_edit)
                ChatConnector.Does.Delete -> context.getString(R.string.chat_does_delete)
                ChatConnector.Does.Send -> context.getString(R.string.chat_does_send)
                null -> connector.tool
            }
        return connector.name + ": " + does + if (connector.about.isEmpty()) "" else " " + context.getString(R.string.chat_quoted, connector.about)
    }
    val own =
        when (act.what) {
            "AskUserQuestion" -> R.string.chat_step_question
            "ExitPlanMode", "EnterPlanMode" -> R.string.chat_step_plan_ready
            "ToolSearch" -> R.string.chat_step_tools
            "Monitor", "TaskOutput", "BashOutput" -> R.string.chat_step_watch
            "TaskStop", "KillShell", "KillBash" -> R.string.chat_step_task_stop
            "SendMessage" -> R.string.chat_step_message
            SEND_FILE -> R.string.chat_step_file
            "CronCreate", "CronDelete", "CronList", "ScheduleWakeup" -> R.string.chat_step_schedule
            else -> null
        }.takeIf { act.verb == Act.Verb.Tool }
    val verb =
        context.getString(
            when (act.verb) {
                Act.Verb.Run -> R.string.chat_step_run
                Act.Verb.Read -> R.string.chat_step_read
                Act.Verb.Write -> R.string.chat_step_write
                Act.Verb.Edit -> R.string.chat_step_edit
                Act.Verb.Delete -> R.string.chat_step_delete
                Act.Verb.Search -> R.string.chat_step_search
                Act.Verb.SearchWeb -> R.string.chat_step_web
                Act.Verb.Subtask -> R.string.chat_step_subtask
                Act.Verb.Plan -> R.string.chat_step_plan
                Act.Verb.Tool -> own ?: R.string.chat_step_tool
            },
        )
    // What a command is run for says it all.
    return if (act.what.isEmpty() || own != null) verb else if (act.verb == Act.Verb.Run && act.what.startsWith(RAW)) "$verb: " + act.what.removePrefix(RAW) else if (act.verb == Act.Verb.Run) act.what.replaceFirstChar { it.uppercase() } else "$verb: " + if (act.verb == Act.Verb.Tool) toolName(act.what) else act.what
}

/** Of one that's new here: ReadMcpResource is three words. */
private fun toolName(name: String) = if (name.matches(Regex("([A-Z][a-z0-9]+){2,}"))) name.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ").lowercase() else name

internal fun telegramWords(
    context: Context,
    ask: ChatAsk,
): String? =
    when (telegramAct(ask.tool)) {
        "send_confirm" -> context.getString(R.string.chat_tg_send)
        "press_confirm" -> context.getString(R.string.chat_tg_press)
        "save_to_saved" -> context.getString(R.string.chat_tg_saved)
        "save_draft" -> context.getString(R.string.chat_tg_draft)
        "mark_read" -> context.getString(R.string.chat_tg_read)
        else -> null
    }

/** What Claude made for the user rather than for the work: what it sent, and what it put among the phone's files. */
internal fun given(
    turn: List<ChatItem>,
): List<String> =
    turn
        .filterIsInstance<ChatItem.Tools>()
        .flatMap { it.steps }
        .filter { it.act?.what == SEND_FILE && !it.failed && it.result != null }
        .flatMap { step -> step.detail.lines().filter { it.startsWith("/") } }

private val TOLD = Regex("`(/sdcard/[^`\\n]+)`|]\\((/sdcard/[^)\\n]+)\\)")

/** Files for the user an answer names, as it's written: whether they're new is known to who looks at them. */
internal fun toldIn(words: String): List<String> = TOLD.findAll(words).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.distinct().toList()

internal fun createdFor(changes: List<FileChange>): List<String> = changes.filter { it.what == ChatUndone.What.Created && it.path.startsWith("/sdcard/") }.map { it.path }

/** Whether a file is spoken of in [items], in Claude's work or words; on the phone by a folder of its own, too, as scripts fill them. */
internal fun namedIn(items: List<ChatItem>): (String) -> Boolean {
    val words = items.filterIsInstance<ChatItem.Tools>().flatMap { it.steps }.map { it.detail } + items.filterIsInstance<ChatItem.Reply>().map { it.text }
    return { path ->
        val folders = if (path.startsWith("/sdcard/")) generateSequence(path.substringBeforeLast('/')) { it.substringBeforeLast('/') }.takeWhile { it.count { c -> c == '/' } > 2 }.toList() else emptyList()
        (folders + path.substringAfterLast('/')).any { name -> words.any { name in it } }
    }
}

/** Phone's files have brackets in their names. */
private const val PATH = "<?(/(?:[^()<>\\n]++|\\([^()\\n]*+\\))+)>?"

private val LINKED = Regex("]\\($PATH\\)")

/** Files the user has seen by the end of [items]: sent, or in the words. */
internal fun shownIn(items: List<ChatItem>): Set<String> = given(items).toSet() + items.filterIsInstance<ChatItem.Reply>().flatMap { reply -> LINKED.findAll(reply.text).map { it.groupValues[1].trim() } }

internal const val SEND_FILE = "SendUserFile"

private val SHOWN_PICTURE = Regex("!\\[[^\\]\\n]*]\\($PATH\\)")

/** Pictures of its own in the answer [text]. */
internal fun picturesIn(text: String): List<String> = SHOWN_PICTURE.findAll(text).map { it.groupValues[1].trim() }.toList()

/** [text] without those of [files] it shows: the notification shows them itself. */
internal fun withoutPictures(
    text: String,
    files: List<String>,
) = SHOWN_PICTURE.replace(text) { if (it.groupValues[1].trim() in files) "" else it.value }.trim()
