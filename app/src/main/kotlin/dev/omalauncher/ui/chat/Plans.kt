package dev.omalauncher.ui.chat

import androidx.compose.ui.semantics.selected
import java.time.YearMonth
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatMode
import dev.omalauncher.chat.ChatPlan
import dev.omalauncher.chat.ChatSchedule
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Fork: what Claude does by itself, and when ([ChatPlan]). */
@Composable
internal fun PlanList(
    store: ChatStore,
    onBack: () -> Unit,
) {
    val schedule = store.schedule
    val context = LocalContext.current
    var edited by remember { mutableStateOf<ChatPlan?>(null) }
    var viewed by remember { mutableStateOf<String?>(null) }
    var held by remember { mutableStateOf(schedule.held()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            held = schedule.held()
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "title") {
                Row(Modifier.padding(top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground, onClick = onBack)
                    BasicText(stringResource(R.string.chat_plans), Modifier.padding(start = 8.dp), style = Sans.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold))
                }
            }
            items(schedule.wrong, key = { "wrong" + it.name }) { WrongPlan(store, it) }
            if (schedule.plans.isEmpty() && schedule.wrong.isEmpty()) {
                item(key = "about") { BasicText(stringResource(R.string.chat_plans_about), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = Sans.copy(color = Faint)) }
                items(listOf(R.string.chat_plan_idea_morning to 8, R.string.chat_plan_idea_updates to 12, R.string.chat_plan_idea_files to 20)) { (idea, hour) ->
                    val text = stringResource(idea)
                    BasicText(
                        text,
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).clickable { edited = newPlan(text).copy(time = LocalTime.of(hour, 0), days = if (hour == 8) emptySet() else setOf(DayOfWeek.SUNDAY)) }.padding(16.dp),
                        style = Sans,
                    )
                }
            }
            if (schedule.plans.isNotEmpty() && held) {
                item(key = "held") {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Tone.waiting.copy(alpha = 0.14f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BasicText(stringResource(R.string.chat_plans_held), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp))
                        Pill(stringResource(R.string.chat_allow), filled = true) { letRun(context) }
                    }
                }
            }
            val next = schedule.plans.associateWith(schedule::nextOf)
            val (coming, over) = schedule.plans.partition { next[it] != null }
            val (today, later) = coming.sortedBy { next[it] }.partition { next[it]?.toLocalDate() == LocalDate.now() }
            for ((name, plans) in listOf(R.string.chat_today to today, R.string.chat_plans_later to later, R.string.chat_plans_over to over)) {
                if (plans.isEmpty()) continue
                item(key = "h$name") { BasicText(stringResource(name), Modifier.semantics { heading() }.padding(start = 12.dp, top = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent)) }
                items(plans, key = { it.name }) { plan -> PlanRow(store, plan) { viewed = plan.name } }
            }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp).clip(RoundedCornerShape(20.dp)).background(Palette.accent).clickable(role = Role.Button) { edited = newPlan("") }.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Glyph(Mark.Plus, Palette.background, 20)
            BasicText(stringResource(R.string.chat_plan_new), style = Sans.copy(color = Palette.background, fontWeight = FontWeight.SemiBold))
        }
        val view = viewed?.let { name -> schedule.plans.firstOrNull { it.name == name } }
        if (view != null && edited == null) PlanView(store, view, { edited = view }) { viewed = null }
        edited?.let { PlanSheet(store, it) { edited = null } }
    }
}

/** A task that can't be read isn't with the others, and never runs: nobody would know. */
@Composable
private fun WrongPlan(
    store: ChatStore,
    wrong: ChatSchedule.Wrong,
) {
    val open = LocalOpenFile.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Tone.bad.copy(alpha = 0.14f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.chat_plan_wrong, wrong.name), style = Sans.copy(fontWeight = FontWeight.Medium))
        BasicText(wrong.why, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 2, overflow = TextOverflow.Ellipsis)
        val ask = stringResource(R.string.chat_plan_wrong_message, wrong.path, wrong.why)
        Pills(Modifier.padding(top = 8.dp)) {
            Pill(stringResource(R.string.chat_plan_wrong_open)) { open(wrong.path) }
            Pill(stringResource(R.string.chat_plan_wrong_fix), filled = true) {
                // Said by the user: it's in the field of a new chat, after what may be there.
                store.openNew().draft.edit { if (ask !in asCharSequence()) append(if (length == 0) ask else "\n\n" + ask) }
            }
        }
    }
}

private fun letRun(context: Context) {
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))
    runCatching { context.startActivity(ask) }.onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
}

internal fun newPlan(
    message: String,
    folder: String? = null,
): ChatPlan = ChatPlan("task-" + (System.currentTimeMillis() / 1000).toString(36), "", message).let { if (folder == null) it else it.copy(folder = folder) }

@Composable
private fun PlanRow(
    store: ChatStore,
    plan: ChatPlan,
    onClick: () -> Unit,
) {
    val kept = store.schedule.kept[plan.name]
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).clickable(onClick = onClick).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(plan.title, style = Sans.copy(fontWeight = FontWeight.Medium, color = if (plan.on) Palette.foreground else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val next = store.schedule.nextOf(plan)
            BasicText(
                timesOf(store, plan),
                style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (next != null) Palette.foreground.copy(alpha = 0.85f) else Faint),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val run = kept?.runs?.firstOrNull()
            val (words, color) =
                when {
                    run != null -> listOf(howOf(run), run.said).filter { it.isNotEmpty() }.joinToString(" · ").replace('\n', ' ') to toneOf(run)
                    kept != null && kept.ranAt > 0 -> stringResource(R.string.chat_plan_ran, clock(kept.ranAt)) to Faint
                    else -> null to Faint
                }
            if (words != null) BasicText(words, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = color), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // One whose day is past has nothing to turn on.
        if (plan.repeat != ChatPlan.Repeat.Once || next(plan)) {
            val on = stringResource(R.string.chat_plan_on)
            Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).toggleable(plan.on, role = Role.Switch) { store.schedule.put(plan.copy(on = it)) }.semantics { contentDescription = on }, contentAlignment = Alignment.Center) { Toggle(plan.on, null) }
        }
    }
}

/** With the next one, where that isn't plain from them. */
@Composable
private fun timesOf(
    store: ChatStore,
    plan: ChatPlan,
): String {
    val times = whenOf(plan).replaceFirstChar { it.uppercase() }
    val next = store.schedule.nextOf(plan)
    return if (plan.repeat == ChatPlan.Repeat.Hours && next != null) times + " · " + dayAndTime(next) else times
}

/** When it was, or what went wrong. */
@Composable
private fun howOf(run: ChatSchedule.Run): String =
    when (run.how) {
        ChatSchedule.Run.How.Working -> stringResource(R.string.chat_working)
        ChatSchedule.Run.How.Done, ChatSchedule.Run.How.Quiet -> clock(run.began)
        ChatSchedule.Run.How.Failed -> stringResource(R.string.chat_run_failed)
        ChatSchedule.Run.How.Stopped -> stringResource(R.string.chat_run_stopped)
        ChatSchedule.Run.How.Cut -> stringResource(R.string.chat_run_cut)
        ChatSchedule.Run.How.Missed, ChatSchedule.Run.How.Busy -> stringResource(R.string.chat_run_missed)
    }

@Composable
private fun toneOf(run: ChatSchedule.Run) =
    when (run.how) {
        ChatSchedule.Run.How.Working -> Tone.working
        ChatSchedule.Run.How.Failed, ChatSchedule.Run.How.Cut -> Tone.bad
        ChatSchedule.Run.How.Missed, ChatSchedule.Run.How.Busy -> Tone.waiting
        else -> Faint
    }

/** What it does, how it went, and what can be done with it. */
@Composable
internal fun PlanView(
    store: ChatStore,
    plan: ChatPlan,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    var removing by remember { mutableStateOf(false) }
    if (!removing) return PlanDetails(store, plan, onEdit, { removing = true }, onDismiss)
    Sheet(stringResource(R.string.chat_plan_remove_ask), { removing = false }) {
        BasicText(plan.title + "\n" + stringResource(R.string.chat_plan_remove_about), Modifier.padding(horizontal = 14.dp), style = Sans.copy(color = Faint))
        Pills(Modifier.padding(top = 18.dp)) {
            Pill(stringResource(R.string.chat_cancel)) { removing = false }
            Pill(stringResource(R.string.chat_delete), filled = true) {
                store.schedule.remove(plan)
                onDismiss()
            }
        }
    }
}

@Composable
private fun PlanDetails(
    store: ChatStore,
    plan: ChatPlan,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(plan.title, onDismiss) {
    val schedule = store.schedule
    val kept = schedule.kept[plan.name]
    BasicText(timesOf(store, plan), Modifier.padding(horizontal = 14.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
    var whole by remember { mutableStateOf(false) }
    BasicText(
        plan.message,
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(18.dp)).background(Container).clickable { whole = !whole }.padding(14.dp),
        style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp),
        maxLines = if (whole) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
    )
    val working = kept?.runs?.firstOrNull()?.how == ChatSchedule.Run.How.Working
    Pills(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Pill(stringResource(R.string.chat_plan_edit), onClick = onEdit)
        Pill(stringResource(R.string.chat_plan_run), filled = true, enabled = !working) { schedule.run(plan) }
    }
    if (plan.repeat != ChatPlan.Repeat.Once || next(plan)) Switch(stringResource(R.string.chat_plan_on), plan.on) { schedule.put(plan.copy(on = it)) }
    val chat = plan.chat ?: kept?.chats?.firstOrNull()
    if (chat != null) Action(stringResource(R.string.chat_plan_open), icon = ChatIcons.Chat, about = store.saved.firstOrNull { it.id == chat }?.title) { store.openId(chat) }
    Action(stringResource(R.string.chat_plan_remove), Palette.red, ChatIcons.Delete, onClick = onRemove)
    SheetHeading(stringResource(R.string.chat_runs))
    val runs = kept?.runs.orEmpty()
    if (runs.isEmpty()) BasicText(if (kept != null && kept.ranAt > 0) stringResource(R.string.chat_plan_ran, clock(kept.ranAt)) else stringResource(R.string.chat_runs_none), Modifier.padding(horizontal = 14.dp, vertical = 4.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
    for ((i, run) in runs.withIndex()) {
        // The latest has the task's latest chat, also before it's written down which. One that never began has none.
        val its = run.chat ?: chat?.takeIf { i == 0 && run.how != ChatSchedule.Run.How.Missed }
        RunRow(run, its?.let { { store.openId(it) } })
    }
    // Those from before it was kept how each went.
    val told = runs.mapNotNullTo(HashSet()) { it.chat }
    for (old in kept?.chats.orEmpty().filter { it !in told }.mapNotNull { id -> store.saved.firstOrNull { it.id == id } }) Choice(clock(old.at), old.title, false) { store.openSaved(old) }
}

@Composable
private fun RunRow(
    run: ChatSchedule.Run,
    onClick: (() -> Unit)?,
) {
    val tone = toneOf(run)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(enabled = onClick != null) { onClick?.invoke() }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(14.dp, 20.dp), contentAlignment = Alignment.Center) {
            when (run.how) {
                ChatSchedule.Run.How.Working -> Pulse(size = 8)
                ChatSchedule.Run.How.Done, ChatSchedule.Run.How.Quiet -> Glyph(Mark.Check, Faint, 13)
                else -> Glyph(Mark.Close, tone, 12)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val well = run.how == ChatSchedule.Run.How.Done || run.how == ChatSchedule.Run.How.Quiet
            val took = if (run.ended > run.began && run.how != ChatSchedule.Run.How.Missed && run.how != ChatSchedule.Run.How.Busy) duration(run.ended - run.began) else null
            BasicText(listOfNotNull(clock(run.began), if (well) null else howOf(run).lowercase(), took).joinToString(" · "), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = if (well) Palette.foreground else tone))
            if (run.late > 0) BasicText(stringResource(R.string.chat_run_late, duration(run.late)), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Tone.waiting))
            val why =
                when (run.how) {
                    ChatSchedule.Run.How.Missed -> stringResource(R.string.chat_run_missed_why, clock(run.due))
                    ChatSchedule.Run.How.Busy -> stringResource(R.string.chat_run_busy_why)
                    ChatSchedule.Run.How.Cut -> stringResource(R.string.chat_run_cut_why)
                    else -> run.said
                }
            if (why.isNotEmpty()) BasicText(why, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun next(plan: ChatPlan) = plan.next(ZonedDateTime.now()) != null

@Composable
internal fun whenOf(plan: ChatPlan): String {
    val time = "%d:%02d".format(plan.time.hour, plan.time.minute)
    return when (plan.repeat) {
        ChatPlan.Repeat.Hours -> pluralStringResource(R.plurals.chat_plan_hours, plan.hours, plan.hours)
        ChatPlan.Repeat.Once -> stringResource(R.string.chat_plan_once_at, plan.date?.let { dayName(it) }.orEmpty(), time)
        ChatPlan.Repeat.Days ->
            when (plan.days) {
                emptySet<DayOfWeek>(), DayOfWeek.entries.toSet() -> stringResource(R.string.chat_plan_daily_at, time)
                WEEKDAYS -> stringResource(R.string.chat_plan_weekdays_at, time)
                else -> stringResource(R.string.chat_plan_days_at, plan.days.sorted().joinToString(", ", transform = ::shortDay), time)
            }
    }
}

private val WEEKDAYS = DayOfWeek.entries.take(5).toSet()

private fun shortDay(day: DayOfWeek) = day.getDisplayName(TextStyle.SHORT, Locale.getDefault())

@Composable
private fun dayName(day: LocalDate): String {
    val context = LocalContext.current
    return when (day) {
        LocalDate.now() -> stringResource(R.string.chat_day_today)
        LocalDate.now().plusDays(1) -> stringResource(R.string.chat_day_tomorrow)
        else -> DateUtils.formatDateTime(context, day.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_NO_YEAR)
    }
}

@Composable
private fun dayAndTime(at: ZonedDateTime) = stringResource(R.string.chat_plan_once_at, dayName(at.toLocalDate()), "%d:%02d".format(at.hour, at.minute))

/** A new one, or to change one there is. */
@Composable
internal fun PlanSheet(
    store: ChatStore,
    from: ChatPlan,
    onDismiss: () -> Unit,
) {
    val schedule = store.schedule
    val there = remember { schedule.plans.any { it.name == from.name } }
    val first = remember { from.copy(days = from.days.ifEmpty { DayOfWeek.entries.toSet() }, date = from.date ?: LocalDate.now().plusDays(1)) }
    // A sheet goes away by a wrong move, or with the launcher: what was written comes back. One begun with words it was given is another task.
    val key = if (there) from.name else null
    val own = there || from.message.isEmpty()
    val left = remember { if (own) schedule.unsaved(key) else null }
    var plan by remember { mutableStateOf(left?.let { it.copy(days = it.days.ifEmpty { DayOfWeek.entries.toSet() }, date = it.date ?: first.date) } ?: first) }
    val message = rememberTextFieldState(plan.message)
    val title = rememberTextFieldState(plan.title)
    var how by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(false) }
    var decided by remember { mutableStateOf(false) }
    var wrote by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        onPauseOrDispose {
            val now = plan.copy(message = message.text.toString(), title = title.text.toString())
            if (!decided && (own || now != first)) {
                schedule.keepUnsaved(key, now.takeIf { it != first })
                wrote = true
            }
        }
    }

    fun decide() {
        decided = true
        if (own || wrote) schedule.keepUnsaved(key, null)
        onDismiss()
    }

    fun whole(): ChatPlan {
        val words = message.text.toString().trim()
        val now = plan.copy(
            message = words,
            title = title.text.toString().trim().ifEmpty { ChatPlan.titleOf(words) },
            days = if (plan.days.size == 7) emptySet() else plan.days,
            date = plan.date.takeIf { plan.repeat == ChatPlan.Repeat.Once },
        )
        // A new time is meant to be kept.
        return if (now.retimed(from)) now.copy(on = true) else now
    }
    Sheet(stringResource(if (there) R.string.chat_plan else R.string.chat_plan_new), onDismiss) {
        val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(16.dp)
        if (left != null) BasicText(stringResource(R.string.chat_plan_unsaved), Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Tone.waiting))
        Field(message, stringResource(R.string.chat_plan_message), box)
        Box(Modifier.height(8.dp))
        Field(title, stringResource(R.string.chat_plan_title), box, lines = 1)
        SheetHeading(stringResource(R.string.chat_plan_when))
        Chips {
            for ((repeat, name) in listOf(ChatPlan.Repeat.Days to R.string.chat_plan_by_days, ChatPlan.Repeat.Hours to R.string.chat_plan_by_hours, ChatPlan.Repeat.Once to R.string.chat_plan_once)) {
                Chip(stringResource(name), plan.repeat == repeat) { plan = plan.copy(repeat = repeat) }
            }
        }
        when (plan.repeat) {
            ChatPlan.Repeat.Days ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (day in DayOfWeek.entries) {
                        val on = day in plan.days
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if (on) Palette.accent else Container).semantics { selected = on }.clickable { plan = plan.copy(days = if (!on) plan.days + day else if (plan.days.size > 1) plan.days - day else plan.days) },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(shortDay(day), style = Sans.copy(fontSize = held(14, 1.2f), lineHeight = held(19, 1.2f), color = if (on) Palette.background else Palette.foreground), maxLines = 1, softWrap = false) }
                    }
                }
            ChatPlan.Repeat.Hours -> Chips { for (n in listOf(1, 2, 3, 4, 6, 12)) Chip(pluralStringResource(R.plurals.chat_plan_hours, n, n), plan.hours == n) { plan = plan.copy(hours = n) } }
            ChatPlan.Repeat.Once ->
                Chips {
                    val today = LocalDate.now()
                    val days = (0L..6L).map(today::plusDays)
                    for (day in days + listOfNotNull(plan.date?.takeIf { it !in days && it > today })) Chip(dayName(day), plan.date == day) { plan = plan.copy(date = day) }
                    Chip(stringResource(R.string.chat_day_other)) { calendar = !calendar }
                }
        }
        if (calendar && plan.repeat == ChatPlan.Repeat.Once) {
            Month(plan.date) {
                plan = plan.copy(date = it)
                calendar = false
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (plan.repeat == ChatPlan.Repeat.Hours) BasicText(stringResource(R.string.chat_plan_counted_from), Modifier.padding(end = 12.dp), style = Sans.copy(fontSize = 15.sp, color = Faint))
            Wheel((0..23).toList(), plan.time.hour) { plan = plan.copy(time = plan.time.withHour(it)) }
            BasicText(":", style = Sans.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold))
            Wheel(((0..55 step 5) + from.time.minute + (left ?: from).time.minute).distinct().sorted(), plan.time.minute) { plan = plan.copy(time = plan.time.withMinute(it)) }
        }
        val next = plan.next(ZonedDateTime.now())
        BasicText(
            if (next == null) stringResource(R.string.chat_plan_past) else stringResource(R.string.chat_plan_next, dayAndTime(next)),
            Modifier.padding(horizontal = 14.dp, vertical = 4.dp).align(Alignment.CenterHorizontally),
            style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (next == null) Tone.bad else Faint),
        )
        Switch(stringResource(R.string.chat_plan_quiet), plan.quiet) { plan = plan.copy(quiet = it) }
        if (plan.repeat != ChatPlan.Repeat.Once && plan.chat == null) Switch(stringResource(R.string.chat_plan_same_chat), plan.sameChat) { plan = plan.copy(sameChat = it) }
        Choice(stringResource(R.string.chat_options), listOf(stringResource(plan.mode.label), store.modelName(plan.model), folderName(plan.folder)).joinToString(" · "), false) { how = !how }
        if (how) {
            SheetHeading(stringResource(R.string.chat_options_mode))
            for (mode in ChatMode.entries) Choice(stringResource(mode.label), stringResource(mode.about), plan.mode == mode) { plan = plan.copy(mode = mode) }
            SheetHeading(stringResource(R.string.chat_options_model))
            Chips {
                Chip(stringResource(R.string.chat_model_default), plan.model == null) { plan = plan.copy(model = null) }
                for (model in store.models.filter { it.id != "default" && !it.id.startsWith("claude-") || it.id == plan.model }) Chip(model.name, plan.model == model.id) { plan = plan.copy(model = model.id) }
            }
            SheetHeading(stringResource(R.string.chat_folder))
            Chips { for (folder in (listOf(plan.folder) + store.folders).distinct().sorted().take(10)) Chip(if (folder == "/root") stringResource(R.string.chat_home) else folderName(folder), plan.folder == folder) { plan = plan.copy(folder = folder) } }
        }
        Pills(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
            Pill(stringResource(R.string.chat_cancel), onClick = ::decide)
            Pill(stringResource(R.string.chat_save), filled = true, enabled = message.text.isNotBlank() && next != null) {
                schedule.put(whole())
                decide()
            }
        }
    }
}

/** Any day from today on. As high for every month, so what's under it stays where it is. */
@Composable
internal fun Month(
    chosen: LocalDate?,
    onPick: (LocalDate) -> Unit,
) {
    val today = LocalDate.now()
    var month by remember { mutableStateOf(YearMonth.from(chosen?.takeIf { it >= today } ?: today)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val back = month > YearMonth.from(today)
            Box(Modifier.alpha(if (back) 1f else 0.3f)) { RoundButton(Mark.Back, stringResource(R.string.chat_month_before), Palette.foreground, enabled = back) { month = month.minusMonths(1) } }
            BasicText(monthName(month), Modifier.weight(1f), style = Sans.copy(fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
            Box(Modifier.scale(-1f, 1f)) { RoundButton(Mark.Back, stringResource(R.string.chat_month_after), Palette.foreground) { month = month.plusMonths(1) } }
        }
        Row(Modifier.padding(vertical = 4.dp)) { for (day in DayOfWeek.entries) BasicText(shortDay(day), Modifier.weight(1f), style = Sans.copy(fontSize = held(13, 1.2f), lineHeight = held(18, 1.2f), color = Faint, textAlign = TextAlign.Center), maxLines = 1, softWrap = false) }
        val before = month.atDay(1).dayOfWeek.ordinal
        for (week in 0..5) {
            Row(Modifier.height(48.dp)) {
                for (n in 0..6) {
                    val day = (week * 7 + n - before + 1).takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { if (day != null) Day(day, day == chosen, day == today, day >= today) { onPick(day) } }
                }
            }
        }
    }
}

@Composable
private fun Day(
    day: LocalDate,
    on: Boolean,
    today: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val whole = dayName(day)
    Box(
        Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = whole
                selected = on
            }.alpha(if (enabled) 1f else 0.38f),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(if (on) Palette.accent else if (today) Container else Color.Transparent), contentAlignment = Alignment.Center) {
            BasicText("${day.dayOfMonth}", style = Sans.copy(fontSize = held(15, 1.3f), lineHeight = held(20, 1.3f), fontWeight = if (on || today) FontWeight.SemiBold else FontWeight.Normal, color = if (on) Palette.background else Palette.foreground))
        }
    }
}

@Composable
private fun Chips(content: @Composable () -> Unit) = FlowRow(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** What's left of its scrolling isn't the sheet's to move by. */
private object Keeps : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ) = available

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ) = available
}

@Composable
private fun Wheel(
    values: List<Int>,
    value: Int,
    onChange: (Int) -> Unit,
) {
    val list = rememberLazyListState(values.indexOf(value).coerceAtLeast(0))
    val change by rememberUpdatedState(onChange)
    // Two of them have to fit beside each other.
    val big = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val row = 48.dp * big
    val middle by remember { derivedStateOf { (list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset * 2 > (list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: Int.MAX_VALUE / 4)) 1 else 0).coerceIn(values.indices) } }
    LaunchedEffect(list) { snapshotFlow { middle }.collect { change(values[it]) } }
    Box(Modifier.nestedScroll(Keeps), contentAlignment = Alignment.Center) {
        Box(Modifier.size(76.dp * big, row).clip(RoundedCornerShape(16.dp)).background(Container))
        LazyColumn(Modifier.width(84.dp * big).height(row * 3), state = list, contentPadding = PaddingValues(vertical = row), flingBehavior = rememberSnapFlingBehavior(list), horizontalAlignment = Alignment.CenterHorizontally) {
            items(values.size) { i ->
                Box(Modifier.height(row), contentAlignment = Alignment.Center) {
                    BasicText("%02d".format(values[i]), style = Sans.copy(fontSize = held(28, 1.5f), lineHeight = held(36, 1.5f), fontWeight = FontWeight.SemiBold, color = if (i == middle) Palette.foreground else Palette.foreground.copy(alpha = 0.3f)))
                }
            }
        }
    }
}

/** Grows with Android's text only so far, where there's no room for more. */
@Composable
internal fun held(
    sp: Int,
    most: Float,
) = with(LocalDensity.current) { (sp * fontScale.coerceAtMost(most)).dp.toSp() }

/** Beside a chat's name: a task began it. */
@Composable
internal fun DeviceMark(device: dev.omalauncher.chat.ChatDevice) = Image(ChatIcons.Laptop, stringResource(R.string.chat_on_device, device.name), Modifier.size(16.dp), colorFilter = ColorFilter.tint(Faint))

@Composable
internal fun ClockMark() = Image(ChatIcons.Clock, stringResource(R.string.chat_plans), Modifier.size(16.dp), colorFilter = ColorFilter.tint(Faint))
