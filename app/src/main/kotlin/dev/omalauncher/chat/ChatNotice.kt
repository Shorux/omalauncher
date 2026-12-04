package dev.omalauncher.chat

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import dev.omalauncher.ChatActivity
import dev.omalauncher.R
import dev.omalauncher.ui.files.mimeOf

/** Fork: something to tell of a chat that isn't in front, and all that can be done about it right there. */
internal data class ChatNotice(
    val id: String?,
    val title: String,
    val what: What,
    val text: String? = null,
    val ask: ChatAsk? = null,
    /** When the limit begins anew, and whether Claude goes on then. */
    val until: Long = 0,
    val planned: Boolean = false,
    val cwd: String = "",
    val suggested: String? = null,
    /** What Claude made for the user, as Linux names it. */
    val files: List<String> = emptyList(),
    /** Of the only file, if it's a picture. */
    val picture: Uri? = null,
    /** It's there, and isn't heard: nothing new, or only a part of what's waited for. */
    val silent: Boolean = false,
) {
    /** Only what needs the user has a color of its own; Android draws Claude's star on it. */
    enum class What(
        val label: Int,
        val color: Int,
    ) {
        Done(R.string.chat_notify_done, CLAUDE),
        Permission(R.string.chat_notify_permission, WAITING),
        Question(R.string.chat_notify_question, WAITING),
        Plan(R.string.chat_notify_plan, WAITING),
        Cut(R.string.chat_notify_cut, BAD),
        Limit(R.string.chat_notify_limit, WAITING),
    }

    /** What the buttons send, to [ChatStore.act]. */
    enum class Does { Allow, Deny, Say, Reply, Suggestion, GoOn, Later, NotLater }

    private val question get() = ask?.questions?.getOrNull(ask.told.size)
    /** Why it was cut off, if that's something the chat has words for. */
    private fun trouble(context: Context) = if (what == What.Cut && text != null) ChatTrouble.told(context, text) else null

    private val onButton get() = suggested != null && suggested.length <= BUTTON

    /** Nothing is agreed to that wasn't there to read. */
    fun words(context: Context): String {
        val first = context.getString(what.label).replaceFirstChar { it.uppercase() }
        val q = question
        return when {
            what == What.Done -> {
                val suggestion = suggested?.takeUnless { onButton || files.size == 1 }
                // Android cuts off what's under its last line, so there's room for the suggestion first.
                val whole = text?.let { plainStart(withoutPictures(it, files), NOTIFIED) }
                val said =
                    when {
                        // Or Android leaves it out.
                        picture != null -> whole?.let { fit(it, BESIDE_PICTURE) }
                        suggestion != null -> whole?.let { fit(it, LINES - lines(context.getString(R.string.chat_notify_suggested, suggestion))) }
                        else -> whole
                    }
                val names = if (picture != null) emptyList() else files.map { it.substringAfterLast('/') }.filter { it !in said.orEmpty() }
                val attached = names.take(FILES).joinToString(", ").ifEmpty { null }?.let { "📎 " + it + if (names.size > FILES) "…" else "" }
                // An answer speaks for itself.
                listOfNotNull(said?.ifEmpty { null }, attached, suggestion?.let { context.getString(R.string.chat_notify_suggested, it) }).joinToString("\n\n").ifEmpty { first }
            }
            q != null -> {
                val named = { i: Int, label: String -> "${i + 1}. $label" + if (label in q.advised) " (${context.getString(R.string.chat_question_advised).lowercase()})" else "" }
                val whole = q.options.mapIndexed { i, (label, about) -> named(i, label) + if (about.isEmpty() || about == label) "" else " — $about" }
                val options = if (whole.sumOf { it.length } <= NOTIFIED) whole else q.options.mapIndexed { i, (label, _) -> named(i, label) }
                val count = if (ask!!.questions.size > 1) context.getString(R.string.chat_notify_of, ask.told.size + 1, ask.questions.size) else first
                (listOf(count, q.question) + options).joinToString("\n")
            }
            ask != null && what == What.Plan -> first + "\n" + plainStart(ask.detail, NOTIFIED)
            ask != null -> {
                val step = telegramWords(context, ask) ?: stepWords(context, ask.act)
                val detail = ask.detail.trim().let { if (readable(context)) it else fit(it, room(scale(context)) - lines(first) - lines(step)) }
                listOfNotNull(first, step.takeUnless { ask.act.what.startsWith(RAW) && detail.isNotEmpty() }, detail.takeUnless { it.isEmpty() || it.equals(step, ignoreCase = true) }).joinToString("\n")
            }
            what == What.Limit -> listOfNotNull(text ?: first, if (planned) context.getString(R.string.chat_go_on_planned, soon(context, until + LATER_MS)) else null).joinToString("\n")
            planned -> listOf(first, (if (trouble(context) == ChatTrouble.Net) (ChatWho.entries.firstOrNull { it.title in text.orEmpty() } ?: ChatWho.Claude).words(context, R.string.chat_net_gone) else plainStart(text.orEmpty(), NOTIFIED)), context.getString(R.string.chat_net_planned)).filter { it.isNotEmpty() }.joinToString("\n")
            else -> listOfNotNull(first, text?.let { plainStart(it, NOTIFIED) }?.ifEmpty { null }).joinToString("\n")
        }
    }

    private fun scale(context: Context) = context.resources.configuration.fontScale

    /** Nothing long is agreed to from its beginning: that's done in the chat, where all of it is. */
    private fun readable(context: Context) = ask != null && ask.fits(context.getString(what.label) + "\n" + (telegramWords(context, ask) ?: stepWords(context, ask.act)), scale(context))

    private fun fit(
        text: String,
        most: Int,
    ): String {
        var left = most.coerceAtLeast(2)
        val out = ArrayList<String>()
        for (line in text.lines()) {
            if (left <= 0) break
            out += if (lines(line) <= left) line else line.take(left * LINE).substringBeforeLast(' ') + "…"
            left -= lines(line).coerceAtLeast(1)
        }
        return out.joinToString("\n") + if (out.size < text.lines().size && out.lastOrNull()?.endsWith("…") == false) "…" else ""
    }

    /** Three at most: Android shows no more. */
    private fun actions(context: Context): List<Notification.Action> {
        id ?: return emptyList()
        val q = question
        return when {
            q != null -> {
                val buttons = if (!q.many && q.options.size == 2) q.options.map { (label, _) -> button(context, Does.Say, label, words = label) } else emptyList()
                val hint = context.getString(if (buttons.isNotEmpty()) R.string.chat_other else if (q.many) R.string.chat_notify_numbers else R.string.chat_notify_number)
                buttons + field(context, Does.Say, context.getString(if (buttons.isNotEmpty()) R.string.chat_other else R.string.chat_answer), hint, if (buttons.isEmpty() && !q.many) q.options.map { it.first } else emptyList())
            }
            ask != null && what == What.Plan -> listOf(field(context, Does.Say, context.getString(R.string.chat_notify_change), context.getString(R.string.chat_plan_change)))
            ask != null ->
                listOfNotNull(
                    button(context, Does.Deny, context.getString(R.string.chat_deny)),
                    if (readable(context)) button(context, Does.Allow, context.getString(R.string.chat_allow)) else open(context, context.getString(R.string.chat_notify_whole)),
                    field(context, Does.Say, context.getString(R.string.chat_notify_else), context.getString(R.string.chat_instead)),
                )
            what == What.Limit ->
                when {
                    until <= System.currentTimeMillis() -> emptyList()
                    planned -> listOf(button(context, Does.NotLater, context.getString(R.string.chat_go_on_drop)))
                    else -> listOf(button(context, Does.Later, context.getString(R.string.chat_go_on_at, soon(context, until + LATER_MS))))
                }
            what == What.Cut -> {
                val why = trouble(context)
                when {
                    planned -> listOf(button(context, Does.NotLater, context.getString(R.string.chat_go_on_drop)))
                    // It's put right in the chat.
                    why?.stays == true -> emptyList()
                    // There already, it goes on at once.
                    why?.ofNet == true -> listOf(button(context, Does.Later, context.getString(R.string.chat_net_button)), reply(context))
                    else -> listOf(button(context, Does.GoOn, context.getString(R.string.chat_continue)), reply(context))
                }
            }
            files.size == 1 -> listOf(file(context, share = false), file(context, share = true), reply(context))
            suggested != null -> listOf(button(context, Does.Suggestion, if (onButton) suggested else context.getString(R.string.chat_notify_send), words = suggested), reply(context))
            else -> listOf(reply(context))
        }
    }

    private fun reply(context: Context) = field(context, Does.Reply, context.getString(R.string.chat_reply), context.getString(R.string.chat_message))

    private fun intent(
        context: Context,
        does: Does,
    ) = Intent(ACTION)
        .setPackage(context.packageName)
        .putExtra(ID, id)
        .putExtra(DOES, does.name)
        .putExtra(TITLE, title)
        .putExtra(CWD, cwd)
        .putExtra(UNTIL, until)
        .putExtra(ASK, ask?.id)
        .putExtra(AT, ask?.told?.size ?: 0)

    private fun code(n: Int) = id.hashCode() * 256 + n

    private fun button(
        context: Context,
        does: Does,
        label: String,
        words: String? = null,
    ): Notification.Action {
        // Two answers to a question differ only in their words.
        val n = does.ordinal + if (does == Does.Say && words == question?.options?.lastOrNull()?.first) Does.entries.size else 0
        val send = PendingIntent.getBroadcast(context, code(n), intent(context, does).putExtra(WORDS, words), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val action = Notification.Action.Builder(null, label, send)
        // Not for whoever picks up a locked phone.
        if (Build.VERSION.SDK_INT >= 31 && does != Does.Deny && does != Does.NotLater) action.setAuthenticationRequired(true)
        return action.build()
    }

    private fun field(
        context: Context,
        does: Does,
        label: String,
        hint: String,
        choices: List<String> = emptyList(),
    ): Notification.Action {
        val input = RemoteInput.Builder(WORDS).setLabel(hint)
        // Android offers them beside the field.
        if (choices.isNotEmpty()) input.setChoices(choices.toTypedArray())
        val send = PendingIntent.getBroadcast(context, code(FIELD + does.ordinal), intent(context, does), (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) or PendingIntent.FLAG_UPDATE_CURRENT)
        val action = Notification.Action.Builder(null, label, send).addRemoteInput(input.build())
        if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true)
        return action.build()
    }

    private fun file(
        context: Context,
        share: Boolean,
    ): Notification.Action {
        val open = PendingIntent.getActivity(context, code(0), ChatActivity.intent(context, id, file = files.single(), share = share), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null, context.getString(if (share) R.string.chat_share else R.string.chat_notify_open), open).build()
    }

    private fun open(
        context: Context,
        label: String,
    ) = Notification.Action.Builder(null, label, PendingIntent.getActivity(context, code(OPEN), ChatActivity.intent(context, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()

    fun build(
        context: Context,
        face: ChatFace,
    ): Notification {
        val name = title.ifEmpty { context.getString(R.string.chat_new) }
        val now = System.currentTimeMillis()
        val claude = face.claude(face.avatar(id, name), id)
        val style = Notification.MessagingStyle(face.user).setConversationTitle(name).setGroupConversation(false)
        // Before the words: folded, Android shows the last one.
        if (picture != null) style.addMessage(Notification.MessagingStyle.Message(files.single().substringAfterLast('/'), now, claude).setData(mimeOf(files.single()) ?: "image/*", picture))
        val n =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(Icon.createWithBitmap(face.mark))
                .setColor(what.color)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setStyle(style.addMessage(words(context), now, claude))
                .setContentIntent(PendingIntent.getActivity(context, id.hashCode(), ChatActivity.intent(context, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                // Or Android counts the suggestion that comes after an answer as another message.
                .setOnlyAlertOnce(true)
                // It takes a version's number for a link to open.
                .setAllowSystemGeneratedContextualActions(false)
                .setGroup(CHANNEL)
                // Of a group, only its summary would be heard.
                .setGroupAlertBehavior(if (silent) Notification.GROUP_ALERT_SUMMARY else Notification.GROUP_ALERT_ALL)
        if (id != null) n.setShortcutId(id)
        actions(context).forEach(n::addAction)
        return n.build()
    }

    companion object {
        const val CHANNEL = "chat"

        /** The id of what several chats are under. */
        const val ALL = 1

        /** The launcher's and the little app's alike: with two chats told of, or more, Android puts them under it. */
        fun summary(
            context: Context,
            face: ChatFace,
        ): Notification =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(Icon.createWithBitmap(face.mark))
                .setColor(CLAUDE)
                .setContentTitle(context.getString(R.string.chat_title))
                .setContentIntent(PendingIntent.getActivity(context, ALL, ChatActivity.intent(context).setAction("all"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .setGroup(CHANNEL)
                .setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
                .setOnlyAlertOnce(true)
                .build()

        internal fun lines(
            text: String,
            scale: Float = 1f,
        ) = if (text.isEmpty()) 0 else text.lines().sumOf { it.length / (LINE / scale).toInt().coerceAtLeast(1) + 1 }

        /** How many of them there are. */
        internal fun room(scale: Float) = (LINES / scale).toInt()

        const val ACTION = "dev.omalauncher.CHAT_ANSWER"
        const val ID = "id"
        const val DOES = "does"
        const val TITLE = "title"
        const val CWD = "cwd"
        const val UNTIL = "until"
        const val ASK = "ask"
        const val AT = "at"
        const val WORDS = "words"

        /** So many letters fit on a notification's button beside another. */
        private const val BUTTON = 22
        private const val FILES = 3

        /** A notification's, with the empty one before a suggestion, and the letters that surely fit on one. */
        private const val LINES = 8
        private const val LINE = 30
        private const val BESIDE_PICTURE = 3
        private const val LATER_MS = 60_000L

        /** Beside [Does], with the codes of which it isn't confused: theirs are broadcasts. */
        private const val OPEN = 1

        /** Where the codes of those with a field begin. */
        private const val FIELD = 100

        /** Its picture's color; the others are told from it, and white is 3:1 on each. */
        private const val CLAUDE = 0xFFD97757.toInt()
        private const val WAITING = 0xFFA87900.toInt()
        private const val BAD = 0xFFC4314B.toInt()
    }
}

/** An answer as [said] in a notification: one of the options, their numbers, or the user's own. */
internal fun ChatQuestion.picked(said: String): String {
    val words = said.trim()
    if (options.any { it.first == words }) return words
    val numbers = words.split(Regex("[\\s,.;]+")).filter { it.isNotEmpty() }.map { it.toIntOrNull()?.takeIf { n -> n in 1..options.size } ?: return words }
    if (numbers.isEmpty() || numbers.size > 1 && !many) return words
    return numbers.distinct().joinToString(", ") { options[it - 1].first }
}

/** The options [answer] names, or null if it's the user's own. */
internal fun ChatQuestion.labels(answer: String): List<String>? {
    if (options.any { it.first == answer }) return listOf(answer)
    return answer.split(", ").takeIf { many && it.all { label -> options.any { o -> o.first == label } } }
}
