package dev.omalauncher.chat

import androidx.compose.runtime.Immutable
import dev.omalauncher.linux.Proot
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Fork: something Claude does by itself when it's time. Each is a file in ~/.config/omalauncher/schedule, so that Claude
 * can make one when asked for it in a chat.
 */
@Immutable
data class ChatPlan(
    /** Of its file, without .json. */
    val name: String,
    val title: String,
    val message: String,
    val folder: String = "${Proot.GUEST_HOME}/claude",
    val repeat: Repeat = Repeat.Days,
    val time: LocalTime = LocalTime.of(9, 0),
    /** Empty is every day. */
    val days: Set<DayOfWeek> = emptySet(),
    /** Every so many, counted from [time]. */
    val hours: Int = 3,
    val date: LocalDate? = null,
    /** Nobody's there to ask. */
    val mode: ChatMode = ChatMode.Auto,
    val model: String? = null,
    val effort: String? = null,
    /** No notification when there's nothing new. */
    val quiet: Boolean = false,
    /** Goes on in one chat rather than beginning a new one each time. */
    val sameChat: Boolean = false,
    /** Goes on in this chat of the user's, as the user left it, or begins one when it's gone. */
    val chat: String? = null,
    val on: Boolean = true,
) {
    enum class Repeat { Days, Hours, Once }

    /** The first time after [from]; null when it has none. */
    fun next(from: ZonedDateTime): ZonedDateTime? {
        val today = from.toLocalDate()

        fun at(day: LocalDate) = day.atTime(time).atZone(from.zone)
        return when (repeat) {
            Repeat.Days -> (0L..7L).map { at(today.plusDays(it)) }.firstOrNull { it > from && (days.isEmpty() || it.dayOfWeek in days) }
            Repeat.Hours -> {
                var next = at(today.minusDays(1))
                while (next <= from) next = next.plusHours(hours.coerceAtLeast(1).toLong())
                next
            }
            Repeat.Once -> date?.let(::at)?.takeIf { it > from }
        }
    }

    /** Whether it goes off at other times than [other]. */
    fun retimed(other: ChatPlan) = repeat != other.repeat || time != other.time || days != other.days || hours != other.hours || date != other.date || on != other.on

    fun chatTitle(): String = if (sameChat) title else title + " · " + LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM"))

    fun toJson(): JSONObject =
        JSONObject().put("title", title).put("message", message).put("folder", folder).apply {
            when (repeat) {
                Repeat.Days -> put("days", if (days.isEmpty()) "daily" else JSONArray(days.sorted().map { it.name.take(3).lowercase() }))
                Repeat.Hours -> put("every_hours", hours)
                Repeat.Once -> put("date", date.toString())
            }
            put("time", "%02d:%02d".format(java.util.Locale.ROOT, time.hour, time.minute))
            put("mode", mode.flag)
            model?.let { put("model", it) }
            effort?.let { put("effort", it) }
            put("quiet", quiet)
            put("same_chat", sameChat)
            chat?.let { put("chat", it) }
            put("on", on)
        }

    companion object {
        const val DIR = "${Proot.GUEST_HOME}/.config/omalauncher/schedule"

        private val CHAT = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        /** Before an answer with nothing new in it. */
        const val QUIET = "[quiet]"

        const val HOW =
            "To do something later or regularly, write a file $DIR/<short-latin-name>.json and the app starts a new chat with its message at that time, also when this one is closed: " +
                "{\"title\":\"…\",\"message\":\"what to do, complete, as the new chat knows nothing of this one\",\"time\":\"09:00\",\"days\":\"daily\" or [\"mon\",\"fri\"], or \"every_hours\":3, or \"date\":\"2030-01-31\" for once," +
                "\"quiet\":true to notify only when there's news, \"chat\":\"<session id>\" to go on in that chat instead of a new one}. What's wrong with such a file is in errors.txt there after a second. Make it at once, with sensible choices, and say what you chose. Cron tools stop with this chat: don't use them for that."

        const val PROMPT = " This chat was begun by the user's schedule and they aren't watching: do it without asking where you can, and keep the answer short, what matters first, as it's read in a notification."

        const val QUIET_PROMPT =
            " The app shows a notification for your final message unless its very first characters are $QUIET. The user asked not to be disturbed for nothing: when there's nothing new, nothing was found or nothing needs them, " +
                "the final message must be \"$QUIET \" and one sentence. When there is something to tell, leave that mark out."

        /** Throws with what's wrong. */
        fun parse(
            name: String,
            text: String,
        ): ChatPlan {
            val o = JSONObject(text)
            val message = o.optString("message").trim().ifEmpty { error("no \"message\"") }
            val days = o.opt("days")
            val date = o.optString("date")
            val repeat = if (date.isNotEmpty()) Repeat.Once else if (o.has("every_hours")) Repeat.Hours else Repeat.Days
            val time = o.optString("time").ifEmpty { if (repeat == Repeat.Hours) "00:00" else error("no \"time\", such as \"09:00\"") }
            return ChatPlan(
                name,
                o.optString("title").trim().ifEmpty { titleOf(message) },
                message,
                o.optString("folder").ifEmpty { "${Proot.GUEST_HOME}/claude" }.replaceFirst(Regex("^~"), Proot.GUEST_HOME),
                repeat,
                runCatching { LocalTime.parse(time.padStart(5, '0')) }.getOrElse { error("can't read the time \"$time\": it's like \"09:00\"") },
                when (days) {
                    null, "daily", "" -> emptySet()
                    is JSONArray -> (0 until days.length()).mapTo(sortedSetOf<DayOfWeek>()) { i -> day(days.getString(i)) }
                    else -> days.toString().split(',', ' ').filter { it.isNotEmpty() }.mapTo(sortedSetOf<DayOfWeek>(), ::day)
                },
                if (repeat == Repeat.Hours) o.optInt("every_hours").takeIf { it in 1..24 } ?: error("\"every_hours\" is from 1 to 24") else 3,
                if (repeat == Repeat.Once) runCatching { LocalDate.parse(date) }.getOrElse { error("can't read the date \"$date\": it's like \"2030-01-31\"") } else null,
                o.optString("mode").let { mode -> if (mode.isEmpty()) ChatMode.Auto else ChatMode.entries.firstOrNull { it.flag == mode } ?: error("\"mode\" is one of ${ChatMode.entries.joinToString { it.flag }}") },
                o.optString("model").ifEmpty { null },
                o.optString("effort").ifEmpty { null },
                o.optBoolean("quiet"),
                o.optBoolean("same_chat"),
                o.optString("chat").ifEmpty { null }?.also { if (!CHAT.matches(it)) error("\"chat\" is a session's id") },
                o.optBoolean("on", true),
            )
        }

        private fun day(s: String) = DayOfWeek.entries.firstOrNull { it.name.take(3).equals(s.trim().take(3), ignoreCase = true) } ?: error("\"$s\" isn't a day: they're mon, tue, wed, thu, fri, sat, sun")

        fun titleOf(message: String) = message.lineSequence().first().trim().let { if (it.length <= 40) it else it.take(40).substringBeforeLast(' ') + "…" }
    }
}
