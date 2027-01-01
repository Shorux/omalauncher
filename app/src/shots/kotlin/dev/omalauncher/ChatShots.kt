package dev.omalauncher

import dev.omalauncher.theme.LightPair
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleFile
import dev.omalauncher.ui.settings.ModeOption
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import dev.omalauncher.ui.setup.Step
import dev.omalauncher.ui.setup.Looks
import dev.omalauncher.ui.setup.HomeBefore
import dev.omalauncher.ui.setup.Look
import dev.omalauncher.ui.setup.FirstRunScreen
import dev.omalauncher.ui.setup.FirstRun
import dev.omalauncher.linux.Stage
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.linux.launcherBinds
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp
import dev.omalauncher.widgets.lang.OwlKind
import dev.omalauncher.widgets.checkSecretsCommand
import dev.omalauncher.widgets.reviewSharedWidgetCommand
import dev.omalauncher.widgets.editWidgetCommand
import dev.omalauncher.widgets.newOwlCommand
import dev.omalauncher.widgets.WidgetSpec
import dev.omalauncher.chat.ChatTrouble
import dev.omalauncher.chat.ChatMode
import dev.omalauncher.chat.ChatTopic
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.chat.picked
import dev.omalauncher.chat.labels
import dev.omalauncher.chat.ChatQuestion
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import dev.omalauncher.ui.chat.AnswerMenu
import dev.omalauncher.ui.chat.Picked
import dev.omalauncher.ui.chat.best
import dev.omalauncher.ui.chat.fit
import dev.omalauncher.ui.chat.fitPath
import dev.omalauncher.ui.chat.put
import dev.omalauncher.ui.chat.spoken
import dev.omalauncher.ui.chat.ReadyScreen
import dev.omalauncher.ui.chat.ReadySheet
import dev.omalauncher.chat.ChatName
import dev.omalauncher.chat.ChatReady
import dev.omalauncher.ui.chat.PlanSheet
import dev.omalauncher.ui.chat.PlanView
import dev.omalauncher.ui.chat.PlanList
import dev.omalauncher.ui.chat.FilesBack
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.chat.ChatPlan
import dev.omalauncher.chat.ChatSchedule
import dev.omalauncher.chat.ChatUndone
import dev.omalauncher.chat.ChatUndo
import org.junit.Assert.assertEquals
import dev.omalauncher.ui.chat.MessageMenu
import dev.omalauncher.ui.chat.Changes
import dev.omalauncher.chat.LineDiff
import dev.omalauncher.chat.FileChange
import dev.omalauncher.ui.chat.chosenWords
import dev.omalauncher.ui.chat.find
import dev.omalauncher.ui.chat.placeOf
import dev.omalauncher.ui.chat.quoteOf
import dev.omalauncher.ui.chat.Details
import dev.omalauncher.ui.chat.Limits
import dev.omalauncher.ui.chat.TurnRows
import dev.omalauncher.chat.ChatChecklist
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.voice.Act
import dev.omalauncher.chat.changes
import dev.omalauncher.chat.namedIn
import dev.omalauncher.chat.ChatThread
import dev.omalauncher.chat.ChatFind
import dev.omalauncher.chat.ChatFill
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatQuote
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import android.app.Application
import android.content.Intent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import dev.omalauncher.chat.ChatQueued
import dev.omalauncher.chat.ChatReader
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatConnector.Does
import dev.omalauncher.chat.ChatLink
import dev.omalauncher.chat.ChatNet
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.telegramAct
import dev.omalauncher.linux.Proot
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.chat.ChatScreen
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * Fork: pictures of the chat with Claude (FORK.md), drawn by the real code from made-up chats, to look at before a build.
 * The size and colors are the owner's phone's.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, shadows = [NoMagnifier::class], qualifiers = "ru-w384dp-h857dp-night-400dpi")
open class ChatShots {
    /** Which of the [PARTS] it is. */
    protected open val part = 0

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val out = File("build/shots").absoluteFile.apply { mkdirs() }
    private lateinit var store: ChatStore
    private val now = System.currentTimeMillis()

    /**
     * In one test: Compose keeps the first one's clock, and in those after it nothing moves or answers a touch. The parts
     * are in processes of their own, side by side. With -Ponly="offline undo" only those are done.
     */
    @Test
    fun all() {
        val failed = ArrayList<String>()
        val all = checks()
        val only = System.getProperty("only").orEmpty().split(' ', ',').filter { it.isNotEmpty() }
        assertTrue("there's no ${only - all.map { it.first }.toSet()}", all.map { it.first }.containsAll(only))
        val ours = all.filter { only.isEmpty() || it.first in only }.filterIndexed { i, _ -> i % PARTS == part }
        for ((name, draw) in ours) {
            val began = System.currentTimeMillis()
            LiveScreen.last = null
            runCatching {
                chats()
                draw()
            }.onFailure {
                it.printStackTrace()
                failed += "$name: $it" + LiveScreen.last?.keep(out, "failed-$name").orEmpty()
            }
            println("took ${System.currentTimeMillis() - began} $name")
        }
        assertTrue(failed.joinToString("\n"), failed.isEmpty())
    }

    private fun checks() =
        listOf<Pair<String, () -> Unit>>(
            "list" to ::list,
            "listLight" to ::listLight,
            "tones" to ::tones,
            "finished" to ::finished,
            "finishedLight" to ::finishedLight,
            "live" to ::live,
            "permission" to ::permission,
            "editPermission" to ::editPermission,
            "plan" to ::plan,
            "question" to ::question,
            "options" to ::options,
            "details" to ::details,
            "limits" to ::limits,
            "limitOut" to ::limitOut,
            "filled" to ::filled,
            "aloud" to ::aloud,
            "attach" to ::attach,
            "fresh" to ::fresh,
            "folded" to ::folded,
            "look" to ::look,
            "menu" to ::menu,
            "woke" to ::woke,
            "agents" to ::agents,
            "updated" to ::updated,
            "recent" to ::recent,
            "queue" to ::queue,
            "commands" to ::commands,
            "cutOff" to ::cutOff,
            "changed" to ::changed,
            "message" to ::message,
            "editing" to ::editing,
            "quotes" to ::quotes,
            "mention" to ::mention,
            "large" to ::large,
            "rewritten" to ::rewritten,
            "search" to ::search,
            "earlier" to ::earlier,
            "undo" to ::undo,
            "letGo" to ::letGo,
            "filesBack" to ::filesBack,
            "times" to ::times,
            "plans" to ::plans,
            "noThoughts" to ::noThoughts,
            "pulled" to ::pulled,
            "diff" to ::diff,
            "given" to ::givenFiles,
            "made" to ::made,
            "found" to ::found,
            "speed" to ::speed,
            "branch" to ::branch,
            "compacted" to ::compacted,
            "notified" to ::notified,
            "toldWhole" to ::toldWhole,
            "acted" to ::acted,
            "sharedIn" to ::sharedIn,
            "named" to ::named,
            "ready" to ::ready,
            "window" to ::window,
            "said" to ::said,
            "ranInChat" to ::ranInChat,
            "telegram" to ::telegram,
            "telegramLong" to ::telegramLong,
            "listed" to ::listed,
            "plansKept" to ::plansKept,
            "delivered" to ::delivered,
            "asking" to ::asking,
            "reading" to ::reading,
            "markdown" to ::markdown,
            "steps" to ::steps,
            "workLines" to ::workLines,
            "checklist" to ::checklist,
            "from" to ::from,
            "autoUpdate" to ::autoUpdate,
            "overTalk" to ::overTalk,
            "behindMenu" to ::behindMenu,
            "seenPictures" to ::seenPictures,
            "devices" to ::devices,
            "projects" to ::projects,
            "tabs" to ::tabs,
            "motion" to ::motion,
            "motionTalk" to ::motionTalk,
            "motionBack" to ::motionBack,
            "drawer" to ::drawer,
            "created" to ::created,
            "code" to ::code,
            "manyChanges" to ::manyChanges,
            "pictures" to ::pictures,
            "writing" to ::writing,
            "offline" to ::offline,
            "codex" to ::codex,
            "opencode" to ::opencode,
            "first" to ::first,
            "homeBefore" to ::homeBefore,
            "mode" to ::mode,
            "toldRight" to ::toldRight,
            "behindLong" to ::behindLong,
            "settings" to ::settings,
            "spent" to ::spent,
            "news" to ::news,
            "links" to ::links,
            "topics" to ::topics,
            "tasks" to ::tasks,
            // The last ones: they change the screen.
            "biggest" to ::biggest,
            "listedBig" to ::listedBig,
            "firstBig" to ::firstBig,
            "tabsBig" to ::tabsBig,
        )

    private fun chats() {
        // The store before is done with, and isn't to write down what was in it over what's next.
        if (::store.isInitialized) {
            store.open.clear()
            store.shown = false
            shadowOf(Looper.getMainLooper()).idle()
        }
        // Those of the stores before would answer a notification's button too.
        shadowOf(context.applicationContext as android.app.Application)
            .registeredReceivers
            .filter { it.intentFilter.hasAction(dev.omalauncher.chat.ChatNotice.ACTION) }
            .forEach { context.applicationContext.unregisterReceiver(it.broadcastReceiver) }
        File(context.filesDir, "arch").deleteRecursively()
        // Claude Code is there, and signed in.
        File(context.filesDir, "arch/root/.claude/.credentials.json").apply { parentFile!!.mkdirs() }.writeText("{}")
        shim.parentFile!!.mkdirs()
        shim.writeText("")
        File(context.noBackupFilesDir, "chat-undo").deleteRecursively()
        context.getSharedPreferences("chat-schedule", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("chat", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("chat-name", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("chat-tasks", Context.MODE_PRIVATE).edit().clear().commit()
        Palette.apply(DARK)
        // The phone hears, so the microphone is there.
        val speaks = ComponentName(context, "dev.omalauncher.SpeakNow")
        shadowOf(context.packageManager).addActivityIfNotPresent(speaks)
        shadowOf(context.packageManager).addIntentFilterForActivity(speaks, android.content.IntentFilter(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { addCategory(android.content.Intent.CATEGORY_DEFAULT) })
        shadowOf(context.applicationContext as Application).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        context.applicationInfo.nativeLibraryDir = File(context.filesDir, "native").path
        store = ChatStore(context, Proot(context, launcherBinds(context)))
        // Only [toldWhole] is about that.
        store.patience = 0
        chat(WORK, "Отступы в виджете погоды", 4) {
            user("Поправь отступы в виджете погоды, текст прилипает к краю", 9)
            thinking("Нужно посмотреть, как виджет задаёт padding. Скорее всего, он ноль у внешнего Column, а радиус углов большой.", 9)
            tool("a1", "Read", JSONObject().put("file_path", "/root/.config/omalauncher/widgets/weather.owl"), 8)
            result("a1", "widget \"weather\" {\n  padding: 0\n}", 8)
            say("Отступ и правда нулевой. Правлю и проверяю картинкой.", 8)
            tool("a2", "Edit", JSONObject().put("file_path", "/root/.config/omalauncher/widgets/weather.owl").put("old_string", "  padding: 0").put("new_string", "  padding: 16"), 7)
            result("a2", "ok", 7)
            tool("a3", "Bash", JSONObject().put("command", "owl-check weather.owl").put("description", "Проверить виджет"), 6)
            result("a3", "weather.owl: compiles", 6)
            say(ANSWER, 5)
            user("Отлично, а температуру сделай крупнее", 5)
            say("Сделал: было 28, стало **36**. Виджет уже обновился на главном экране.", 4)
        }
        chat(id(2), "Лаунчер, близкий к оригиналу", 25) {
            user("Обновился", 26)
            say("Вижу, стоит новая версия.", 25)
        }
        chat(id(3), "Расходы за ноябрь", 60 * 20) {
            user("Сколько ушло на такси?", 60 * 20 + 1)
            say("1 240 000 сум.", 60 * 20)
        }
        chat(id(4), "Длинное название чата, которое точно не поместится в одну строку", 60 * 70) {
            user("объедени эти 2 виджета в один", 60 * 70 + 1)
            say("Готово.", 60 * 70)
        }
        chat(id(5), "Учебные заметки", 60 * 24 * 20) {
            user("Собери конспект", 60 * 24 * 20 + 1)
            say("Собрал.", 60 * 24 * 20)
        }
        store.learned(JSONObject().put("models", JSONArray(MODELS)).put("commands", JSONArray(COMMANDS)), ChatWho.Claude)
        store.limited(
            JSONObject()
                .put("five_hour", JSONObject().put("utilization", 37).put("resets_at", Instant.ofEpochMilli(now + 2 * 3_600_000L + 60_000).toString()))
                .put("seven_day", JSONObject().put("utilization", 88).put("resets_at", Instant.ofEpochMilli(now + 50 * 3_600_000L).toString())),
            ChatWho.Claude,
        )
        store.pin(WORK, true)
        store.shown = true
        settle { store.listed && store.saved.size == 5 }
    }

    private fun opened(): ChatSession {
        store.openSaved(store.saved.first { it.id == WORK })
        return store.current!!.also { s -> settle { !s.loading && s.items.isNotEmpty() } }
    }

    private fun working(): ChatSession {
        val s = opened()
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"$WORK","permissionMode":"auto"}"""))
        stream(s, """{"type":"message_start"}""")
        stream(s, """{"type":"content_block_start","content_block":{"type":"thinking"}}""")
        stream(s, """{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"Температура крупнее, но теперь влажность уезжает на вторую строку. Уменьшу её подпись и проверю на узкой плитке."}}""")
        s.read(
            JSONObject("""{"type":"assistant","message":{"content":[{"type":"tool_use","id":"b1","name":"Bash","input":{"command":"owl-check weather.owl && cat out.txt","description":"Проверить виджет на узкой плитке"}}]}}"""),
        )
        return s
    }

    private fun stream(
        s: ChatSession,
        event: String,
    ) = s.read(JSONObject().put("type", "stream_event").put("event", JSONObject(event)))

    private fun asks(
        s: ChatSession,
        tool: String,
        input: JSONObject,
        suggestions: String = "[]",
    ) = s.read(JSONObject().put("type", "control_request").put("request_id", "r1").put("request", JSONObject().put("subtype", "can_use_tool").put("tool_name", tool).put("input", input).put("permission_suggestions", JSONArray(suggestions))))

    private fun list() = shot("01-list") { App() }

    private fun listLight() {
        Palette.apply(LIGHT)
        shot("02-list-light") { App() }
    }

    /** Every color that means something reads on the chat's cards, in any theme, and is of its own hue. */
    private fun tones() {
        val ristretto = DARK + mapOf("blue" to "#f38d70", "yellow" to "#f9cc6c", "magenta" to "#a8a9eb", "orange" to "#fb9a77")
        val latte = mapOf("mode" to "light", "background" to "#eff1f5", "foreground" to "#4c4f69", "blue" to "#1e66f5", "yellow" to "#df8e1d", "green" to "#40a02b", "red" to "#d20f39", "magenta" to "#ea76cb")
        val grey = mapOf("mode" to "dark", "background" to "#000000", "foreground" to "#ffffff", "blue" to "#888888", "yellow" to "#cccccc", "green" to "#aaaaaa", "red" to "#777777")
        for (theme in listOf(DARK, LIGHT, ristretto, latte, grey, emptyMap())) {
            Palette.apply(theme)
            val tone = dev.omalauncher.ui.chat.Tone
            val card = Palette.foreground.copy(alpha = 0.12f).compositeOver(Palette.background)
            val all = listOf(tone.working, tone.waiting, tone.good, tone.bad, tone.thought, tone.orange)
            for ((i, color) in all.withIndex()) {
                val c = tone.contrast(color, card)
                assertTrue("$i of $theme: $c", c >= 4.5f)
            }
            for (ground in listOf(card, Palette.background)) assertTrue("the ring in $theme", tone.contrast(tone.waitingMark, ground) >= 3f)
            assertEquals("$theme", all.size, all.toSet().size)
            assertTrue("a blue that's blue in $theme", tone.working.blue > tone.working.red)
        }
        Palette.apply(ristretto)
        val s = working()
        store.show(null)
        val others = store.saved.map { it.id }.filter { it != WORK }
        store.cut = setOf(others[0])
        store.elsewhere = setOf(others[1])
        store.unread = setOf(others[2])
        shot("84-colors") { App() }
        // One that has just begun isn't above the pinned ones.
        store.openNew()
        val begun = store.current!!
        begun.title = "Нарисуй простую картинку"
        stream(begun, """{"type":"message_start"}""")
        assertTrue(begun.busy)
        begun.items.add(ChatItem.User(-30, "Нарисуй простую картинку", emptyList()))
        store.show(null)
        shot("89-just-begun") { App() }
        store.open -= begun
        Palette.apply(LIGHT)
        shot("85-colors-light") { App() }
        asks(s, "Bash", JSONObject().put("command", "rm -r ~/.cache/old-widgets").put("description", "Удалить старый кеш"))
        shot("86-waits-light") { App() }
        store.cut = emptySet()
        store.elsewhere = emptySet()
        store.unread = emptySet()
    }

    private fun finished() {
        opened()
        shot("03-finished") { App() }
    }

    private fun finishedLight() {
        Palette.apply(LIGHT)
        opened()
        shot("04-finished-light") { App() }
    }

    private fun live() {
        val s = working()
        s.queued += ChatQueued("q1", "И сразу проверь светлую тему")
        s.read(JSONObject("""{"type":"system","subtype":"background_tasks_changed","tasks":[{"task_id":"t1","description":"Дождаться сборки"}]}"""))
        shot("05-live") { App() }
    }

    private fun permission() {
        val s = working()
        asks(s, "Bash", JSONObject().put("command", "rm -r ~/.cache/old-widgets").put("description", "Удалить старый кеш"), """[{"type":"addRules"}]""")
        shot("06-permission") { App() }
    }

    private fun editPermission() {
        val s = working()
        asks(s, "Edit", JSONObject().put("file_path", "/root/.config/omalauncher/widgets/weather.owl").put("old_string", "fontSize: 28").put("new_string", "fontSize: 36\nfontWeight: 700"))
        shot("07-permission-edit") { App() }
    }

    private fun plan() {
        val s = working()
        asks(s, "ExitPlanMode", JSONObject().put("plan", "## Что сделаю\n\n1. Увеличу температуру\n2. Уменьшу подпись влажности\n\n## Проверка\n\nСниму картинку виджета на узкой и широкой плитке."))
        shot("08-plan") { App() }
    }

    private fun question() {
        val s = working()
        asks(
            s,
            "AskUserQuestion",
            JSONObject("""{"questions":[{"question":"Какой размер плитки сделать основным?","header":"Размер","options":[{"label":"4×2 (Recommended)","description":"Шире, влезает прогноз на три дня"},{"label":"2×2","description":"Только температура и значок"}],"multiSelect":false}]}"""),
        )
        val q = s.asks.single().questions.single()
        assertEquals(listOf("4×2", "2×2"), q.options.map { it.first })
        assertEquals(setOf("4×2"), q.advised)
        shot("09-question") { App() }
    }

    private fun options() {
        opened()
        shot("10-options", MODEL) { App() }
    }

    private fun details() {
        opened()
        shot("11-details", HEADER) { App() }
        shot("180-chat-menu", MORE) { App() }
        Palette.apply(LIGHT)
        shot("181-chat-menu-light", MORE) { App() }
        Palette.apply(DARK)
    }

    private fun limits() {
        opened()
        shot("40-limits", LIMITS) { App() }
    }

    private fun attach() {
        opened()
        shot("12-attach", PLUS) { App() }
    }

    /** A chat on the user's Mac: in the list with a laptop, begun there over ssh with Tailscale turned on, and when it doesn't answer. */
    private fun devices() {
        val mac = dev.omalauncher.chat.ChatDevice("Мак", "mac", dev.omalauncher.chat.ChatDevices.TAILSCALE, "/Users/demo", listOf("/Users/demo/work/app", "/Users/demo"))
        store.devices.all = listOf(mac)
        val told = ArrayList<String>()
        store.devices.tell = { told += it }
        val there = "/Users/demo/work/app"
        val dir = File(context.filesDir, "arch/root/.claude/projects/-Users-demo-work-app").apply { mkdirs() }
        val lines = Lines().apply {
            user("Почему падает сборка приложения?", 6)
            say("Не хватало ключа подписи в local.properties. Добавил, сборка проходит.", 5)
        }.lines + JSONObject().put("type", "custom-title").put("customTitle", "Сборка на маке").toString()
        File(dir, "${id(8)}.jsonl").apply {
            writeText(lines.joinToString("\n", postfix = "\n").replace("\"SESSION\"", "\"${id(8)}\"").replace("\"/root/claude\"", "\"$there\"").replace("\"\\/root\\/claude\"", "\"$there\""))
            setLastModified(now - 5 * 60_000L)
        }
        store.refresh()
        settle { store.saved.size == 6 }
        val saved = store.saved.first { it.id == id(8) }
        assertEquals(there, saved.cwd)
        assertEquals(mac, store.devices.of(saved.cwd))
        assertNull(store.devices.of("/root/claude"))
        // The phone's own folders don't take the Mac's.
        assertFalse(store.folders.any { it.startsWith("/Users/") })
        shot("272-device-list") { App() }
        // Only its newest chats are here: the rest are a tap away.
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            assertTrue(screen.has("Ещё чаты: Мак"))
            // The quick filter: this phone's alone, then the Mac's, then all again.
            assertTrue(screen.has("Сборка на маке"))
            screen.press("Телефон")
            screen.pass()
            assertFalse(screen.has("Сборка на маке"))
            assertFalse(screen.has("Ещё чаты: Мак"))
            screen.picture("272b-device-filter")
            screen.press("Мак")
            screen.pass()
            assertTrue(screen.has("Сборка на маке"))
            screen.press("Все")
            screen.pass()
        }
        assertNull(store.view.where)

        // A new one there: where it runs is chosen before the folder.
        store.openNew()
        settle { store.current != null }
        val fresh = store.current!!
        fresh.cwd = there
        assertEquals(mac, fresh.device)
        shot("273-device-new") { App() }
        val command = fresh.command()
        assertTrue(command, command.startsWith("exec ssh -T -o BatchMode=yes") && "'mac'" in command && "omarchat.env" in command && "exec claude -p" in command)
        assertFalse("the phone's folders aren't there", "/sdcard" in command)
        assertTrue(store.devices.command(mac, there, "claude", waitForVpn = true).contains("getent hosts"))

        // Tailscale: turned on for it, and off ten minutes after the last chat there, as it was this that turned it on.
        shadowOf(context.packageManager).installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = dev.omalauncher.chat.ChatDevices.TAILSCALE_APP
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = dev.omalauncher.chat.ChatDevices.TAILSCALE_APP }
            },
        )
        assertTrue(store.devices.wantVpn(mac))
        assertEquals(listOf(dev.omalauncher.chat.ChatDevices.CONNECT), told)
        store.devices.ended { false }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(9))
        assertEquals(1, told.size)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        assertEquals(listOf(dev.omalauncher.chat.ChatDevices.CONNECT, dev.omalauncher.chat.ChatDevices.DISCONNECT), told)
        // One the user turned on is theirs: nothing is said to it after.
        store.devices.ended { false }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(11))
        assertEquals(2, told.size)

        // The Mac doesn't answer: said in the chat's words, to go on from once it does.
        store.openSaved(saved)
        settle { store.current?.id == id(8) && store.current!!.items.size >= 2 }
        val s = store.current!!
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(8)}","permissionMode":"default"}"""))
        stream(s, """{"type":"message_start"}""")
        assertTrue(s.busy)
        s.ended(255, "ssh: Could not resolve hostname macbook-pro: Name or service not known")
        val away = context.getString(R.string.chat_device_away_vpn, "Мак")
        assertTrue(s.items.any { it is ChatItem.Note && it.text == away && it.canContinue })
        shot("274-device-away") { App() }
        assertTrue(dev.omalauncher.chat.ChatDevices.away("ssh: connect to host macbook-pro port 22: Operation timed out"))
        assertFalse(dev.omalauncher.chat.ChatDevices.away("API Error: 500"))

        // Begun there by something else (its scheduler) and still at it: not cut off, followed, and not gone on with here meanwhile.
        val busyId = id(9)
        File(dir, "$busyId.jsonl").writeText(
            Lines().apply { user("Разбери задачу из трекера", 1) }.lines.joinToString("\n", postfix = "\n")
                .replace("\"SESSION\"", "\"$busyId\"").replace("\"/root/claude\"", "\"$there\"").replace("\"\\/root\\/claude\"", "\"$there\""),
        )
        val heard = System.currentTimeMillis() / 1000
        store.devices.all = listOf(mac.copy(running = setOf(busyId), ok = heard))
        store.refresh()
        settle { store.saved.any { it.id == busyId } }
        store.openSaved(store.saved.first { it.id == busyId })
        settle { store.current?.id == busyId && store.current!!.items.isNotEmpty() }
        val b = store.current!!
        b.follow()
        settle { b.runningOn == "Мак" }
        assertTrue(b.busyElsewhere)
        assertFalse(b.items.any { it is ChatItem.Note })
        b.draft.edit { append("И ещё") }
        assertFalse("a second Claude would split it", b.sends)
        shot("275-device-running") { App() }
        // Over there without an answer: cut off now, and said as of there, not of this phone.
        store.devices.all = listOf(mac.copy(running = emptySet(), ok = heard))
        b.follow()
        settle { b.runningOn == null && b.items.any { it is ChatItem.Note } }
        assertTrue(b.items.any { it is ChatItem.Note && it.text == context.getString(R.string.chat_cut_there, "Мак") && it.canContinue })
        assertTrue(b.sends)
        b.draft.edit { replace(0, length, "") }

        // One never reached yet has no home, and is still offered: choosing it reaches it (it once wasn't, and nothing could begin there).
        store.devices.all = listOf(mac.copy(home = "", folders = emptyList()))
        store.openNew()
        settle { store.current?.id == null }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            assertTrue(screen.has("Где"))
            assertTrue(screen.has("Мак"))
        }
    }

    /** A chat in [cwd], [minutesAgo] old. */
    private fun chatIn(
        id: String,
        cwd: String,
        title: String,
        minutesAgo: Int,
    ) {
        val dir = File(context.filesDir, "arch/root/.claude/projects/" + cwd.replace('/', '-')).apply { mkdirs() }
        val lines = Lines().apply {
            user("Вопрос про $title", minutesAgo + 1)
            say("Ответ про $title.", minutesAgo)
        }.lines + JSONObject().put("type", "custom-title").put("customTitle", title).toString()
        File(dir, "$id.jsonl").apply {
            writeText(lines.joinToString("\n", postfix = "\n").replace("\"SESSION\"", "\"$id\"").replace("\"/root/claude\"", "\"$cwd\"").replace("\"\\/root\\/claude\"", "\"$cwd\""))
            setLastModified(now - minutesAgo * 60_000L)
        }
    }

    /** The list by projects (ChatListView): pinned ones above, projects in the user's order, folded, a few of each, filters. */
    private fun projects() {
        // The order: by the latest chat until one is moved, then as put, and a new one on top.
        val latest = mapOf("a" to 3L, "b" to 2L, "c" to 1L)
        assertEquals(listOf("a", "b", "c"), dev.omalauncher.chat.ChatListView.sorted(latest, emptyList()))
        assertEquals(listOf("a", "c", "b"), dev.omalauncher.chat.ChatListView.sorted(latest, listOf("c", "b", "gone")))
        // One older than all those put, brought later from another computer, goes after them.
        assertEquals(listOf("a", "c", "b", "d"), dev.omalauncher.chat.ChatListView.sorted(latest + ("d" to 0L), listOf("c", "b")))
        val site = "/root/projects/site"
        val sites = (1..7).map { "00000000-0000-0000-0000-0000000001%02d".format(it) }
        for ((i, id) in sites.withIndex()) chatIn(id, site, "Сайт, задача ${i + 1}", 30 + i)
        chatIn("00000000-0000-0000-0000-000000000201", "/root/notes", "Заметки к экзамену", 60 * 48)
        store.refresh()
        settle { store.saved.size == 13 }
        val view = store.view
        assertFalse(view.byProjects)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            assertFalse(screen.has("site, чатов"))
            screen.press("Вид списка")
            screen.picture("278-view")
            screen.press("По проектам")
            assertTrue(view.byProjects)
            screen.back()
            // Only what's on the screen is there to find: the list is lazy.
            assertTrue(screen.has("claude, чатов: 3") && screen.has("site, чатов: 7"))
            // Pinned ones are above all projects, whichever they're of.
            assertTrue(screen.y("Закреплённые") < screen.y("claude, чатов"))
            assertTrue(screen.y("Отступы в виджете погоды") < screen.y("claude, чатов"))
            assertTrue(screen.y("claude, чатов") < screen.y("site, чатов"))
            screen.picture("275-projects")
            // Folded, its header alone, kept.
            screen.press("claude, чатов")
            assertTrue("/root/claude" in view.folded)
            assertFalse(screen.has("Учебные заметки"))
            // Five of a project, then the rest on asking.
            assertTrue(screen.has("Сайт, задача 5") && !screen.has("Сайт, задача 6"))
            screen.press("Ещё 2")
            assertTrue(screen.has("Сайт, задача 6"))
            screen.press("site, чатов")
            assertFalse(screen.has("Сайт, задача 1"))
            // The latest first, until moved.
            assertTrue(screen.y("site, чатов") < screen.y("Домашняя, чатов: 1") && screen.y("Домашняя, чатов") < screen.y("notes, чатов: 1"))
            // Moved by its sheet: to the top, then one down.
            screen.hold("notes, чатов")
            screen.press("Наверх")
            assertTrue(screen.y("notes, чатов") < screen.y("claude, чатов"))
            assertEquals("/root/notes", view.order.first())
            screen.hold("claude, чатов")
            screen.press("Ниже")
            assertTrue(screen.y("site, чатов") < screen.y("claude, чатов"))
            // Still under the pinned ones.
            assertTrue(screen.y("Закреплённые") < screen.y("notes, чатов"))
            // The order sheet: arrows beside each, and a drag by the handle.
            screen.hold("notes, чатов")
            screen.press("Порядок проектов")
            screen.picture("277-order")
            screen.press("Ниже · notes")
            assertEquals(listOf(site, "/root/notes"), view.order.take(2))
            val handle = screen.y("Перетащить «Домашняя»")
            val density = context.resources.displayMetrics.density
            val tall = 857 * density
            // From the last place to the first, by the middle of its handle.
            screen.drag(40f / 384, (handle + 24 * density) / tall, byY = -3 * 56 * density / tall)
            assertEquals("Домашняя on top: ${view.order}", "/root", view.order.first())
            screen.press("Снова по свежести")
            assertTrue(view.order.isEmpty())
            screen.press("Свернуть все")
            assertTrue(view.folded.containsAll(listOf(site, "/root/notes", "/root", "/root/claude")))
            screen.press("Развернуть все")
            assertTrue(view.folded.isEmpty())
            screen.back()

            // A folder by a name of the user's: in its header, the chips of the list by time and of a new chat; empty, its path's again.
            screen.hold("site, чатов")
            screen.press("Переименовать")
            screen.replace("Сайт клиента")
            screen.press("Сохранить")
            assertEquals("Сайт клиента", view.names[site])
            assertTrue(screen.has("Сайт клиента, чатов: 7"))
            screen.picture("279-folder-renamed")
            view.byProjects(false)
            screen.pass()
            assertTrue(screen.has("Сайт клиента") && !screen.has("site"))
            view.byProjects(true)
            screen.pass()
            screen.hold("Сайт клиента, чатов")
            screen.press("Переименовать")
            screen.replace("")
            screen.press("Сохранить")
            assertNull(view.names[site])
            assertTrue(screen.has("site, чатов: 7"))

            // A chat's own: the command to go on with it, its folder.
            screen.hold("Учебные заметки")
            assertTrue(screen.has("Открыть папку"))
            screen.press("Скопировать команду продолжения")
            val copied = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
            assertEquals(dev.omalauncher.ui.chat.resumeCommand(store.saved.first { it.id == id(5) }), copied)
            assertTrue(copied, copied.startsWith("cd ") && copied.endsWith("claude --resume ${id(5)}"))

            // Unread only: the rest out of sight, and the button says so.
            store.unread = setOf(id(3))
            view.unreadOnly(true)
            screen.pass()
            assertTrue(screen.has("Расходы за ноябрь") && !screen.has("Учебные заметки") && !screen.has("Отступы в виджете погоды"))
            assertTrue(screen.has("Вид списка, Только непрочитанные"))
            store.unread = emptySet()
            screen.pass()
            assertTrue(screen.has("Непрочитанных нет"))
            screen.press("Показать все")
            assertFalse(view.unreadOnly)
            assertTrue(screen.has("Учебные заметки"))
            // The view itself stays as chosen.
            assertTrue(view.byProjects)
        }
        Palette.apply(LIGHT)
        shot("276-projects-light") { App() }
        Palette.apply(DARK)
    }

    /** The bar with the tabs, the projects, and the names the icons say. */
    private fun tabs() {
        val site = "/root/projects/site"
        for (i in 1..3) chatIn("00000000-0000-0000-0000-00000000030$i", site, "Сайт, задача $i", 40 + i)
        store.refresh()
        settle { store.saved.size == 8 }
        store.unread = setOf("00000000-0000-0000-0000-000000000302")
        val view = store.view
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            for (name in listOf("Чаты", "Проекты", "Задачи", "Созданное", "Меню")) assertTrue(name, screen.has(name))
            assertEquals(emptyList<String>(), screen.nameless())
            screen.picture("400-tabs-chats")
            // Held, an icon says what it is, and says nothing after a while.
            assertFalse(screen.says("Проекты"))
            screen.hold("Проекты")
            assertTrue(screen.says("Проекты"))
            screen.picture("401-tabs-named")
            // By the clock on the wall: such waits don't go by the frames.
            settle { screen.pass(1); !screen.says("Проекты") }

            screen.press("Проекты", frames = 4)
            screen.picture("402-tabs-going")
            screen.pass()
            assertTrue(screen.has("Удержи проект"))
            assertTrue(screen.y("claude, чатов: 4") < screen.y("site, чатов: 3"))
            assertEquals(emptyList<String>(), screen.nameless())
            screen.picture("403-projects-none-pinned")
            screen.hold("site, чатов")
            screen.picture("404-project-menu")
            screen.press("Закрепить")
            assertEquals(listOf(site), view.pinned)
            assertFalse(screen.has("Удержи проект"))
            assertTrue(screen.y("site, чатов") < screen.y("claude, чатов"))
            screen.picture("405-projects-pinned")
            // Kept for another launcher over the same settings.
            assertEquals(listOf(site), dev.omalauncher.chat.ChatListView(context.getSharedPreferences("chat", Context.MODE_PRIVATE)).pinned)

            screen.press("site, чатов")
            assertTrue(screen.has("Сайт, задача 1") && screen.has("Назад") && screen.has("Созданное") && !screen.has("Отступы в виджете погоды"))
            screen.picture("406-project")
            // The same menu as in the list, over the bar.
            screen.hold("Сайт, задача 1")
            assertTrue(screen.has("Скопировать команду продолжения"))
            screen.picture("407-project-chat-menu")
            screen.back()
            assertFalse(screen.has("Скопировать команду продолжения"))
            assertTrue(screen.has("Сайт, задача 1"))
            // A new chat there is in that folder.
            screen.press("Новый чат")
            assertEquals(site, store.current!!.cwd)
            // In a conversation there's no bar.
            assertFalse(screen.has("Созданное"))
            screen.back()
            assertTrue("back where it was", screen.has("Сайт, задача 1"))
            screen.back()
            assertTrue(screen.has("claude, чатов: 4"))
            screen.press("Порядок проектов")
            assertTrue(screen.has("Перетащить") && !screen.has("Свернуть все"))
            screen.back()

            screen.press("Задачи")
            assertTrue(screen.has("Все проекты") && screen.has("Добавь задачу"))
            screen.picture("408-tasks")
            // Back goes to the first tab before it leaves.
            screen.back()
            assertTrue(screen.has("Отступы в виджете погоды"))
        }
        Palette.apply(LIGHT)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("409-tabs-chats-light")
            screen.press("Проекты")
            screen.picture("410-projects-light")
        }
        Palette.apply(DARK)
    }

    /** How the chat moves, as Claude Duet: pages out of their rows and back, tabs aside, a message out of the field. */
    private fun motion() {
        store.unread = setOf(WORK)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            val row = screen.y("Отступы в виджете погоды")
            screen.press("Отступы в виджете погоды", frames = 0)
            screen.film("450-row-grows", 9)
            screen.pass()
            val s = store.current!!
            settle { screen.pass(1); !s.loading && s.items.isNotEmpty() }
            screen.pass(40)
            assertFalse("what's under it is gone", screen.has("Созданное"))
            assertTrue(screen.has("Новое"))
            screen.picture("451-news")
            screen.scroll(500f)
            screen.picture("452-news-seen")

            // Held by the gesture, the list is seen behind it; taken back, all is as it was.
            screen.backHeld(0.8f, goes = false) {
                assertTrue(screen.has("Созданное"))
                screen.picture("453-held")
            }
            screen.pass()
            assertTrue(store.current === s && !screen.has("Созданное"))
            screen.backHeld(0.8f, goes = true) {}
            assertEquals(null, store.current)
            screen.film("454-goes-back", 9)
            screen.pass()
            assertFalse(screen.has("Сообщение"))
            assertEquals("the list is where it was", row, screen.y("Отступы в виджете погоды"), 1f)

            // Read by now, it's opened without the line, and at once: it isn't read again.
            screen.press("Отступы в виджете погоды", frames = 0)
            assertTrue(store.current === s && !s.loading && s.items.isNotEmpty())
            screen.pass()
            assertFalse(screen.has("Новое"))
            screen.back()
            screen.press("Новый чат", frames = 0)
            screen.film("455-button-grows", 9)
            screen.pass()
            assertTrue(screen.has("Сообщение"))
            screen.back()

            screen.press("Проекты", frames = 0)
            screen.film("456-tabs-aside", 8)
            screen.pass()
            screen.press("claude, чатов", frames = 0)
            screen.film("457-project-grows", 8)
            screen.pass()
            assertTrue(screen.has("Назад"))
            screen.back()
            screen.press("Чаты", frames = 0)
            screen.film("458-tabs-back", 8)
            screen.pass()
            screen.press("Меню", frames = 0)
            screen.film("459-drawer", 8)
            screen.pass()
        }
    }

    /** The same within a talk: a message goes from what was tapped, the work's drop widens, the field gives way to reading. */
    private fun motionTalk() {
        // It hears, and is silent.
        val claude = File(context.filesDir, "native/libproot.so")
        claude.parentFile!!.mkdirs()
        claude.writeText(CLAUDE.replace("LOG", File(context.filesDir, "claude.log").path).replace("silent", "узкой"))
        assertTrue(claude.setExecutable(true))
        val s = opened()
        store.keepReady(null, ChatReady("Проверь на узкой плитке", true))
        try {
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.pass()
                screen.press("Проверь на узкой плитке", frames = 0)
                screen.film("460-words-fly", 10)
                screen.film("461-drop", 10, each = 4)
                assertTrue(s.busy && screen.has("Проверь на узкой плитке"))
            }
        } finally {
            store.ready.toList().forEach { store.keepReady(it, null) }
            store.open.toList().forEach { it.end() }
            claude.delete()
        }
    }

    /** What was said before is read: the field gives way, and what's read stays. */
    private fun motionBack() {
        val s = opened()
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"$WORK","permissionMode":"auto"}"""))
        stream(s, """{"type":"message_start"}""")
        stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
        for (n in 1..14) stream(s, JSONObject().put("type", "content_block_delta").put("delta", JSONObject().put("type", "text_delta").put("text", "Часть $n: виджет берёт погоду раз в час и хранит последнюю, поэтому без интернета на экране остаётся прежняя, а не пустая плитка.\n\n")).toString())
        s.read(JSONObject().put("type", "result").put("result", "Готово"))
        store.keepReady(null, ChatReady("Сохрани в Git", true))
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.shows("Часть 14")
            assertTrue(screen.has("Прикрепить"))
            screen.scroll(600f)
            val at = screen.y("Часть 11")
            screen.scroll(600f)
            // It's given way by now, and what's read went by as much as it was scrolled and no more.
            screen.pass(20)
            assertEquals(at + 600f, screen.y("Часть 11"), 3f)
            assertFalse(screen.has("Прикрепить"))
            screen.picture("462-field-less")
            assertEquals(emptyList<String>(), screen.nameless())
            // Also past the end of the newest answer, where a short one begins.
            repeat(14) {
                screen.scroll(300f)
                assertTrue("the way down stays, step $it", screen.has("К последнему") && !screen.has("Прикрепить"))
            }
            screen.press("К последнему", frames = 0)
            screen.film("463-field-again", 8)
            screen.pass()
            assertTrue(screen.has("Прикрепить"))
            screen.shows("Часть 14")
            screen.press("Действия с чатом", frames = 0)
            screen.film("464-menu", 6)
            screen.back()
        }
    }

    /** The drawer: by its button, by a finger, and all its ways. */
    private fun drawer() {
        val mac = dev.omalauncher.chat.ChatDevice("Мак", "mac", "", "/Users/demo", listOf("/Users/demo/app", "/Users/demo"), ok = now / 1000)
        store.devices.all = listOf(mac)
        chatIn(id(8), "/Users/demo/app", "Сборка на маке", 8)
        chatIn(id(7), "/root", "Утренняя сводка", 12)
        chatIn(id(6), "/root/notes", "Заметки к экзамену", 14)
        store.refresh()
        settle { store.saved.size == 8 }
        store.unread = setOf(id(2))
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Меню", frames = 3)
            screen.picture("420-drawer-coming")
            screen.pass()
            assertTrue(screen.has("Недавние") && screen.has("Ещё") && screen.has("Компьютеры"))
            assertTrue(screen.has("На устройстве «Мак»") && screen.has("На телефоне"))
            // What's behind it isn't there for TalkBack.
            assertTrue(screen.tells("Недавние") && !screen.tells("Созданное"))
            assertEquals(emptyList<String>(), screen.nameless())
            screen.picture("421-drawer")
            assertFalse(screen.tells("Учебные заметки"))
            screen.press("Показать больше")
            assertTrue(screen.tells("Учебные заметки"))
            screen.back()
            assertTrue(!screen.has("Недавние") && screen.tells("Созданное"))

            // By a finger from anywhere, there and back; let go early it returns.
            screen.drag(0.2f, 0.6f, byX = 0.6f) { screen.picture("422-drawer-pulled") }
            screen.pass()
            assertTrue(screen.has("Недавние"))
            screen.drag(0.7f, 0.6f, byX = -0.6f)
            screen.pass()
            assertFalse(screen.has("Недавние"))
            // Up and down is the list's.
            screen.drag(0.5f, 0.6f, byY = -0.2f)
            screen.pass()
            assertFalse(screen.has("Недавние"))

            screen.press("Меню")
            screen.press("По расписанию", last = true)
            assertTrue(screen.has("Расписание") && !screen.has("Недавние"))
            screen.back()

            screen.press("Меню")
            screen.press("Компьютеры")
            assertTrue(screen.has("На связи"))
            screen.picture("423-computers")
            screen.press("Мак", last = true)
            assertEquals("mac", store.view.where)
            assertTrue(screen.has("Сборка на маке") && !screen.has("Заметки к экзамену"))
            store.view.where(null)

            // Its search is the list's, from any of the tabs.
            screen.press("Проекты")
            screen.press("Меню")
            screen.press("Поиск", last = true)
            screen.type("экзамен")
            assertTrue(screen.has("Заметки к экзамену") && !screen.has("Сборка на маке"))
            screen.picture("424-search")
            screen.back()

            // The filters are the same, too.
            screen.press("Меню")
            screen.press("Вид списка", last = true)
            screen.press("Только непрочитанные")
            screen.back()
            assertTrue(screen.tells("Недавние") && screen.tells("Лаунчер, близкий к оригиналу") && !screen.tells("Заметки к экзамену"))
            store.view.unreadOnly(false)
            screen.pass()
            screen.press("Сборка на маке", last = true)
            assertEquals(id(8), store.current?.id)
            assertFalse(screen.has("Недавние"))
            // In a conversation a finger to the side is the conversation's.
            screen.drag(0.2f, 0.5f, byX = 0.6f)
            screen.pass()
            assertFalse(screen.has("Недавние"))
            store.show(null)
            screen.pass()
            screen.press("Меню")
            screen.press("Новый чат", last = true)
            assertNull(store.current!!.id)
            store.show(null)
        }
        // Where Android's animations are off it's there at once.
        val part = LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Меню", frames = 2)
            screen.x("Недавние")
        }
        android.provider.Settings.Global.putFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.press("Меню", frames = 2)
                val whole = screen.x("Недавние")
                assertTrue("$part, then $whole", whole > part && whole >= 0f)
                screen.pass()
                assertEquals(whole, screen.x("Недавние"), 0.5f)
            }
        } finally {
            android.provider.Settings.Global.putFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
        Palette.apply(LIGHT)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Меню")
            screen.picture("425-drawer-light")
        }
        Palette.apply(DARK)
        store.devices.all = emptyList()
    }

    /** What Claude made in all the chats, by their transcripts. */
    private fun created() {
        val shop = File(context.filesDir, "arch/root/shop").apply { mkdirs() }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Созданное")
            settle { screen.pass(1); store.created.all != null }
            screen.pass()
            assertTrue(screen.has("Пока ничего нет"))
            screen.picture("430-created-none")
        }

        fun drawn(
            name: String,
            w: Int,
            h: Int,
            color: Int,
        ) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).let { b ->
            b.eraseColor(color)
            Canvas(b).drawCircle(w / 2f, h / 3f, w / 4f, android.graphics.Paint().apply { this.color = android.graphics.Color.WHITE })
            File(shop, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        drawn("logo.png", 400, 400, 0xFF336699.toInt())
        drawn("page.png", 300, 900, 0xFF996633.toInt())
        File(shop, "Отчёт о продажах.md").writeText("# Продажи за ноябрь\n\nВыручка выросла на 12 %.\n\n- Ковры: 40\n- Доставка: 12\n")
        File(shop, "data.bin").writeBytes(ByteArray(300) { (it % 7).toByte() })
        File(context.filesDir, "arch/tmp").mkdirs()
        File(context.filesDir, "arch/tmp/try.txt").writeText("x")
        chat(id(6), "Магазин", 3) {
            user("Сделай логотип и отчёт", 9)
            tool("w1", "Write", JSONObject().put("file_path", "/root/shop/Отчёт о продажах.md").put("content", "# Продажи"), 8)
            result("w1", "ok", 8)
            tool("w2", "Write", JSONObject().put("file_path", "/tmp/try.txt").put("content", "x"), 8)
            result("w2", "ok", 8)
            tool("w3", "Write", JSONObject().put("file_path", "/root/shop/gone.md").put("content", "x"), 7)
            result("w3", "ok", 7)
            tool("w4", "SendUserFile", JSONObject().put("files", JSONArray(listOf("/root/shop/logo.png", "/root/shop/page.png", "/root/shop/data.bin"))), 5)
            result("w4", "ok", 5)
            tool("w5", "Read", JSONObject().put("file_path", "/root/shop/unmade.md"), 4)
            say("Готово.", 3)
        }
        store.refresh()
        settle { store.saved.size == 6 }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Созданное")
            settle { screen.pass(1); store.created.all?.size == 4 }
            // Neither what's for a while only, nor what's gone.
            assertEquals(setOf("logo.png", "page.png", "data.bin", "Отчёт о продажах.md"), store.created.all!!.map { it.path.substringAfterLast('/') }.toSet())
            assertEquals("the newest first", "Отчёт о продажах.md", store.created.all!!.last().path.substringAfterLast('/'))
            assertTrue(store.created.all!!.all { it.chat == id(6) })
            screen.pass()
            assertEquals(emptyList<String>(), screen.nameless())
            screen.picture("431-created")
            screen.press("Картинки")
            assertTrue(screen.has("logo.png") && !screen.has("data.bin"))
            screen.press("Файлы")
            assertTrue(screen.has("data.bin") && !screen.has("logo.png"))
            screen.press("Все")
            screen.press("logo.png, действия")
            assertTrue(screen.has("Магазин") && screen.has("Поделиться"))
            screen.picture("432-created-menu")
            screen.press("Открыть чат")
            assertEquals(id(6), store.current?.id)
            screen.back()
            assertTrue("the same tab", screen.has("data.bin"))
        }
        // Read again from what was kept, and only what's new since.
        val again = dev.omalauncher.chat.ChatCreated(File(context.filesDir, "arch/root/.claude/projects"), File(context.noBackupFilesDir, "chat-created")) { store.place(it) }
        kotlinx.coroutines.runBlocking { again.look() }
        assertEquals(store.created.all, again.all)
        File(shop, "logo.png").delete()
        kotlinx.coroutines.runBlocking { again.look() }
        assertEquals(3, again.all!!.size)
        Palette.apply(LIGHT)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Созданное")
            screen.pass()
            screen.picture("433-created-light")
        }
        Palette.apply(DARK)
        File(context.noBackupFilesDir, "chat-created").delete()
    }

    /** With letters twice as big, on a small screen. */
    private fun tabsBig() {
        org.robolectric.RuntimeEnvironment.setQualifiers("+w320dp-h700dp")
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.hold("Созданное")
            screen.picture("440-big-tabs")
            screen.press("Проекты")
            screen.picture("441-big-projects")
            screen.press("Меню")
            screen.picture("442-big-drawer")
        }
    }

    private fun fresh() {
        store.openNew()
        shot("13-new") { App() }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            val between = (screen.y("Сообщение") - screen.y("~/claude")) / context.resources.displayMetrics.density
            assertTrue("the choices are clear of the field: $between", between > 60)
        }
    }

    private fun folded() {
        chat(id(7), "Свёрнутая работа", 2) {
            user("Проверь виджет", 18)
            thinking("Посмотрю на него.", 18)
            tool("d1", "Bash", JSONObject().put("command", "owl-check").put("description", "Проверить виджет"), 17)
            result("d1", "ok", 16)
            say("Смотрю дальше.", 15)
            tool("d2", "Read", JSONObject().put("file_path", "/root/a.owl"), 14)
            result("d2", "ok", 14)
            say("Виджет в порядке, ошибок нет.", 2)
        }
        store.refresh()
        settle { store.saved.size == 6 }
        store.openSaved(store.saved.first { it.id == id(7) })
        settle { store.current!!.items.size > 2 }
        shot("16-folded") { App() }
        shot("17-unfolded", FOLD) { App() }
    }

    /** As the Claude app looks and moves: the greeting, the heading, a turn's work in a sheet, what comes to the talk. */
    /** Settings › what's new: after the first build with it, after one that adds something, and after it's been read. */
    private fun news() {
        val prefs = dev.omalauncher.storage.LauncherData.prefs(context)
        prefs.edit().clear().commit()

        fun news(
            version: String,
            vararg titles: String,
        ) = dev.omalauncher.system.ForkNews(context, version, "## 2026-12-28\n" + titles.joinToString("\n") { "- **$it.** О чём" } + "\n## 2026-12-01\n- **Давнее.**")
        val first = news("1", "А")
        assertFalse(first.updated)
        assertEquals(listOf("А"), first.fresh.map { it.title })
        val second = news("2", "А", "Б")
        assertTrue(second.updated && second.unseen)
        assertEquals("not read yet, so both", listOf("А", "Б"), second.fresh.map { it.title })
        second.seen()
        assertFalse(news("2", "А", "Б").unseen)
        val third = news("3", "А", "Б", "В")
        assertEquals(listOf("В"), third.fresh.map { it.title })
        assertEquals(listOf("А", "Б", "Давнее"), third.earlier.flatMap { it.items }.map { it.title })
        prefs.edit().clear().commit()
        for ((name, colors) in listOf("dark" to THEME_DARK, "light" to THEME_LIGHT)) {
            Palette.apply(colors)
            shot("450-news-$name") { dev.omalauncher.ui.settings.NewsScreen(dev.omalauncher.system.ForkNews(context)) {} }
        }
        prefs.edit().clear().commit()
    }

    private fun look() {
        val account = File(context.filesDir, "arch/root/.claude.json")
        val themes = listOf("dark" to THEME_DARK, "light" to THEME_LIGHT)
        for ((name, colors) in themes) {
            Palette.apply(colors)
            account.writeText("""{"oauthAccount":{"displayName":"Вера Лисова"}}""")
            store.openNew()
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                settle { screen.has("Привет, Вера") }
                screen.pass()
                screen.shows("Рабочая папка")
                assertFalse(screen.has("Лисова"))
                assertEquals(emptyList<String>(), screen.nameless())
                screen.picture("280-greeting-$name")
            }
        }
        account.delete()
        store.openNew()
        LiveScreen(context, out).use { screen ->
            screen.show(keyboard = 290) { App() }
            settle { screen.has("Привет") }
            assertFalse("no name, no comma", screen.has("Привет,"))
            screen.pass()
            screen.picture("281-greeting-keyboard")
        }
        store.current = null
        openedAs("Виджет погоды") {
            user("Сделай температуру крупнее и проверь в обеих темах", 9)
            thinking("Сначала посмотрю, как виджет устроен сейчас: где задан размер и какие у плитки отступы.", 9)
            tool("l1", "Read", JSONObject().put("file_path", "/root/claude/weather.owl"), 8)
            result("l1", "widget \"weather\" { }", 8)
            say("Нашёл размер. Увеличу его и заодно подниму подпись влажности, иначе на узкой плитке она уедет на вторую строку.", 8)
            tool("l2", "Edit", JSONObject().put("file_path", "/root/claude/weather.owl").put("old_string", "fontSize: 28").put("new_string", "fontSize: 36\nfontWeight: 700"), 7)
            result("l2", "ok", 7)
            tool("l3", "Bash", JSONObject().put("command", "owl-check weather.owl --width 320").put("description", "Проверить узкую плитку"), 6)
            failedResult("l3", "Exit code 1\nweather.owl:12: строка не помещается", 6)
            tool("l4", "Grep", JSONObject().put("pattern", "lineHeight"), 5)
            result("l4", "weather.owl:14", 5)
            tool("l5", "WebSearch", JSONObject().put("query", "перенос строк на узкой плитке"), 5)
            result("l5", "ok", 5)
            tool("l6", "mcp__claude_ai_Notion__search", JSONObject().put("query", "погода"), 4)
            result("l6", "ok", 4)
            tool("l7", "Bash", JSONObject().put("command", "owl-check weather.owl").put("description", "Проверить обе темы"), 4)
            result("l7", "ok", 3)
            say("Температура крупнее, подпись на месте. В обеих темах плитка ровная.", 2)
        }
        for ((name, colors) in themes) {
            Palette.apply(colors)
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.picture("282-talk-$name")
                screen.press("7 действий", frames = 4)
                screen.picture("283-sheet-comes-$name")
                screen.pass()
                screen.shows("Проверить узкую плитку")
                assertEquals(emptyList<String>(), screen.nameless())
                screen.picture("284-sheet-$name")
                // A step is a page of the same sheet, which stays as high, and goes back to where the list was.
                screen.press("Изменён weather.owl", last = true)
                screen.shows("fontWeight")
                screen.shows("Завершено")
                assertFalse(screen.has("Поиск «lineHeight»"))
                assertEquals(emptyList<String>(), screen.nameless())
                screen.picture("285-sheet-opened-$name")
                screen.press("Назад", last = true)
                screen.shows("Поиск «lineHeight»")
                screen.press("Проверить узкую плитку")
                screen.shows("Не вышло")
                screen.shows("строка не помещается")
                screen.picture("285-sheet-failed-$name")
                screen.back()
                screen.shows("Поиск «lineHeight»")
                screen.press("Нашёл размер")
                screen.shows("Сказано по ходу")
                screen.picture("285-sheet-said-$name")
            }
        }
        Palette.apply(THEME_DARK)
        // Drawn up by a finger it's as high as it can be, and the words of its steps go on from there.
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("7 действий")
            val at = screen.y("Прочитан weather.owl")
            screen.drag(0.5f, 0.8f, byY = -0.35f)
            screen.pass()
            assertTrue("it's higher", screen.y("Прочитан weather.owl") < at - 100)
            screen.shows("Проверить обе темы")
            screen.picture("286-sheet-high")
            screen.drag(0.5f, 0.3f, byY = 0.5f)
            screen.pass()
            assertFalse("and away with the finger", screen.has("Проверить узкую плитку"))
        }
        // Where the phone's animations are off nothing moves.
        android.provider.Settings.Global.putFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        shadowOf(Looper.getMainLooper()).idle()
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("7 действий", frames = 3)
            val at = screen.y("Прочитан weather.owl")
            screen.pass()
            assertEquals("it's in its place at once", at, screen.y("Прочитан weather.owl"), 1f)
        }
        android.provider.Settings.Global.putFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        // Twice as large letters still have room.
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("7 действий")
            screen.picture("289-sheet-big")
        }
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
        // What comes, comes in; what was there is there.
        val s = store.current!!
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(9)}","permissionMode":"auto"}"""))
            s.read(JSONObject().put("type", "assistant").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_use").put("id", "l8").put("name", "Bash").put("input", JSONObject().put("command", "owl-check").put("description", "Проверить широкую плитку"))))))
            s.read(JSONObject().put("type", "user").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_result").put("tool_use_id", "l8").put("content", "ok")))))
            screen.pass()
            stream(s, """{"type":"message_start"}""")
            stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
            stream(s, JSONObject().put("type", "content_block_delta").put("delta", JSONObject().put("type", "text_delta").put("text", "На широкой плитке тоже ровно.")).toString())
            screen.pass(4)
            screen.picture("287-words-come")
            screen.pass()
            screen.picture("288-words-came")
        }
        Palette.apply(DARK)
    }

    /** Claude goes on by itself after what it left in the background; its answer from before stays in sight. */
    /** Agents Claude gave work to: at it, done, and read back from the transcripts. */
    private fun agents() {
        val s = working()
        val names = listOf("Разобрать уведомления" to "x1", "Сравнить листы с Material 3" to "x2", "Найти, где теряется черновик" to "x3")

        fun sys(
            what: String,
            n: Int,
            vararg more: Pair<String, Any>,
        ) = s.read(JSONObject().put("type", "system").put("subtype", what).put("task_id", names[n].second).put("tool_use_id", "ag$n").also { for ((k, v) in more) it.put(k, v) })

        fun did(
            n: Int,
            name: String,
            input: JSONObject,
        ) = s.read(JSONObject().put("type", "assistant").put("parent_tool_use_id", "ag$n").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_use").put("id", "in$n").put("name", name).put("input", input)))))

        names.forEachIndexed { n, (about, _) ->
            s.read(JSONObject().put("type", "assistant").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_use").put("id", "ag$n").put("name", "Agent").put("input", JSONObject().put("description", about).put("prompt", "Прочитай код чата и скажи, что в нём можно улучшить. Ничего не меняй: нужен только список с местами в коде и причинами, по одной строке на каждое."))))))
            sys("task_started", n, "task_type" to "local_agent", "is_backgrounded" to false)
        }
        did(0, "Read", JSONObject().put("file_path", "/root/src/chat/ChatNotice.kt"))
        did(1, "Grep", JSONObject().put("pattern", "RoundedCornerShape"))
        sys("task_progress", 1, "usage" to JSONObject().put("tool_uses", 4))
        sys("task_notification", 2, "status" to "completed", "summary" to "Черновик «теряется» при выходе.", "usage" to JSONObject().put("tool_uses", 12).put("duration_ms", 95_000))
        s.read(JSONObject("""{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"ag2","content":"Черновик теряется при выходе."}]}}"""))
        val card = s.items.last() as ChatItem.Tools
        assertTrue(card.ofAgents)
        assertEquals(listOf(true, true, false), card.steps.map { s.atWork(it) })
        assertEquals(listOf(0, 4, 12), card.steps.map { it.agent!!.tools })
        assertEquals(95_000L, card.steps[2].agent!!.let { it.ended - it.began })
        shot("98-agents") { App() }

        val dir = File(context.filesDir, "arch/root/.claude/projects").walk().first { it.name == "$WORK.jsonl" }.parentFile!!
        val own = File(dir, "$WORK/subagents").apply { mkdirs() }

        fun line(
            type: String,
            content: Any,
            n: Int,
        ) = JSONObject().put("type", type).put("isSidechain", true).put("uuid", "u$n").put("timestamp", "2026-12-03T10:00:0$n.000Z").put("message", JSONObject().put("role", type).put("content", content)).toString() + "\n"

        fun use(
            id: String,
            name: String,
            input: JSONObject,
        ) = JSONArray().put(JSONObject().put("type", "tool_use").put("id", id).put("name", name).put("input", input))
        val record = File(own, "agent-x1.jsonl")
        record.writeText(
            line("user", "Прочитай код чата", 1) +
                line("assistant", use("s1", "Grep", JSONObject().put("pattern", "NotificationCompat")), 2) +
                line("user", JSONArray("""[{"type":"tool_result","tool_use_id":"s1","content":"ChatNotice.kt:41"}]"""), 3) +
                line("assistant", JSONArray("""[{"type":"text","text":"Уведомления собираются в одном месте, смотрю его."}]"""), 4) +
                line("assistant", use("s2", "Read", JSONObject().put("file_path", "/root/src/chat/ChatNotice.kt")), 5),
        )
        shot("99-agent", long = true) { Over { dev.omalauncher.ui.chat.AgentSheet(store, s, "ag0", {}) {} } }
        record.appendText(line("assistant", JSONArray().put(JSONObject().put("type", "text").put("text", "Нашёл два места:\n\n- **Картинка** сжимается дважды, `ChatNotice.kt:88`\n- Текст рядом с ней режется на трёх строках")), 6))
        val work = dev.omalauncher.chat.agentWork(record, "")
        assertTrue(work.report!!.startsWith("Нашёл два места"))
        assertEquals(listOf("s2", "Уведомления собираются в одном месте, смотрю его.", "s1"), work.did.map { (it as? dev.omalauncher.chat.ChatStep)?.id ?: it })
        sys("task_notification", 0, "status" to "completed", "summary" to "Нашёл", "usage" to JSONObject().put("tool_uses", 2).put("duration_ms", 31_000))
        sys("task_notification", 1, "status" to "failed", "summary" to "Нет сети")
        shot("100-agent-done", long = true) { Over { dev.omalauncher.ui.chat.AgentSheet(store, s, "ag0", {}) {} } }
        shot("101-agents-done") { App() }

        // One in the background: told of when it ends, by its own name and not by its report.
        s.read(JSONObject("""{"type":"assistant","message":{"content":[{"type":"tool_use","id":"bg","name":"Agent","input":{"description":"Проверить сборку","prompt":"Проверь"}}]}}"""))
        s.read(JSONObject("""{"type":"system","subtype":"background_tasks_changed","tasks":[{"task_id":"y1","description":"Проверить сборку"}]}"""))
        s.read(JSONObject("""{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"bg","content":"Async agent launched successfully.\nagentId: y1 (internal ID)"}]}}"""))
        s.read(JSONObject("""{"type":"assistant","parent_tool_use_id":"bg","message":{"content":[{"type":"tool_use","id":"z","name":"Read","input":{"file_path":"/root/log.txt"}}]}}"""))
        assertTrue(s.atWork(s.agentStep("y1")!!))
        shot("102-agent-behind") { App() }
        s.read(JSONObject("""{"type":"result","result":"Жду."}"""))
        assertTrue(s.atWork(s.agentStep("y1")!!))
        // Where Claude decides what's allowed, the report comes by a call of its own.
        val report = "**Сборка: сводка**\n\nСборка \"зелёная\": прошла за 7 минут, все 34 проверки на месте.\n\n- APK весит 41 МБ, на 200 КБ больше прошлого\n- предупреждений нет"
        s.read(JSONObject().put("type", "assistant").put("parent_tool_use_id", "bg").put("message", JSONObject().put("content", use("h", "SubagentHandback", JSONObject().put("message", report)))))
        s.read(JSONObject("""{"type":"system","subtype":"task_notification","task_id":"y1","tool_use_id":"bg","status":"completed","summary":"This agent's report was delivered to you as a message from \"y1\" (its SubagentHandback call).","summary_is_report":true}"""))
        s.read(JSONObject("""{"type":"system","subtype":"background_tasks_changed","tasks":[]}"""))
        assertFalse(s.atWork(s.agentStep("y1")!!))
        stream(s, """{"type":"message_start"}""")
        assertEquals("Проверить сборку", (s.items.last() as ChatItem.Woke).ended.single().about)
        assertTrue((s.items.last() as ChatItem.Woke).ended.single().said.startsWith("Сборка \"зелёная\""))
        stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
        stream(s, """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Сборка прошла, можно обновляться."}}""")
        s.read(JSONObject("""{"type":"result","result":"Сборка прошла, можно обновляться."}"""))
        shot("103-agent-report") { App() }

        // From a transcript.
        val items = ArrayList<ChatItem>()
        val thread = dev.omalauncher.chat.ChatThread(items)
        for (l in listOf(
            """{"type":"assistant","uuid":"1","timestamp":"2026-12-03T10:00:00.000Z","message":{"content":[{"type":"tool_use","id":"f","name":"Agent","input":{"description":"Первый","prompt":"п"}},{"type":"tool_use","id":"g","name":"Agent","input":{"description":"Второй","prompt":"п"}}]}}""",
            """{"type":"user","uuid":"2","timestamp":"2026-12-03T10:00:09.000Z","message":{"content":[{"type":"tool_result","tool_use_id":"f","content":"[Subagent hand-back] Not the user.\nThe report follows:\n  Первое\n  Второе"}]},"toolUseResult":{"status":"completed","agentId":"a1","totalDurationMs":7000,"totalToolUseCount":3}}""",
            """{"type":"user","uuid":"3","timestamp":"2026-12-03T10:00:09.000Z","message":{"content":[{"type":"tool_result","tool_use_id":"g","content":"Async agent launched successfully.\nagentId: a2 (internal)"}]},"toolUseResult":{"status":"async_launched","agentId":"a2"}}""",
        )) {
            thread.saved(JSONObject(l), "")
        }

        fun agent(n: Int) = (items.first() as ChatItem.Tools).steps[n].agent!!
        assertEquals(listOf("a1", 3, 7000L, dev.omalauncher.chat.ChatEnded.How.Done), agent(0).let { listOf(it.id, it.tools, it.ended - it.began, it.how) })
        assertEquals("Первое\nВторое", agent(0).said)
        assertEquals(listOf("a2", true, null), agent(1).let { listOf(it.id, it.behind, it.how) })
        thread.saved(JSONObject().put("type", "user").put("uuid", "4").put("timestamp", "2026-12-03T10:05:00.000Z").put("message", JSONObject().put("content", "<task-notification>\n<task-id>a2</task-id>\n<status>completed</status>\n<summary>Agent \"Второй\" finished</summary>\n<result>**Всё** хорошо</result>\n<usage><tool_uses>8</tool_uses><duration_ms>60000</duration_ms></usage>\n</task-notification>")), "")
        assertEquals("Всё хорошо", agent(1).said)
        assertEquals("Всё хорошо", (items.last() as ChatItem.Woke).ended.single().said)
        assertEquals(listOf(8, 60_000L, dev.omalauncher.chat.ChatEnded.How.Done), agent(1).let { listOf(it.tools, it.ended - it.began, it.how) })
        // Claude answers the report, and only then is it told that the agent ended.
        items.clear()
        for (l in listOf(
            """{"type":"assistant","uuid":"1","timestamp":"2026-12-03T10:00:00.000Z","message":{"content":[{"type":"tool_use","id":"h","name":"Agent","input":{"description":"Третий","prompt":"п"}}]}}""",
            """{"type":"user","uuid":"2","timestamp":"2026-12-03T10:00:01.000Z","message":{"content":[{"type":"tool_result","tool_use_id":"h","content":"Async agent launched successfully.\nagentId: a3 (internal)"}]},"toolUseResult":{"status":"async_launched","agentId":"a3"}}""",
            """{"type":"assistant","uuid":"3","timestamp":"2026-12-03T10:00:02.000Z","message":{"content":[{"type":"text","text":"Жду."}]}}""",
            """{"type":"user","isMeta":true,"uuid":"4","timestamp":"2026-12-03T10:01:00.000Z","origin":{"kind":"peer","from":"a3","handback":true,"handbackReportText":"**Всё** на месте","name":"Explore"},"message":{"content":"Another Claude session sent a message"}}""",
            """{"type":"assistant","uuid":"5","timestamp":"2026-12-03T10:01:05.000Z","message":{"content":[{"type":"text","text":"Готово."}]}}""",
            """{"type":"user","uuid":"6","timestamp":"2026-12-03T10:01:06.000Z","message":{"content":"<task-notification>\n<task-id>a3</task-id>\n<status>completed</status>\n<summary>Agent \"Третий\" finished</summary>\n<result>This agent's report was delivered to you as a message from a3.\n</result>\n<usage><tool_uses>5</tool_uses><duration_ms>60000</duration_ms></usage>\n</task-notification>"}}""",
        )) {
            thread.saved(JSONObject(l), "")
        }
        assertEquals(listOf("Tools", "Reply", "Woke", "Reply"), items.map { it.javaClass.simpleName })
        assertEquals(listOf("Третий", "Всё на месте"), (items[2] as ChatItem.Woke).ended.single().let { listOf(it.about, it.said) })
        assertEquals(listOf("Всё на месте", 5), agent(0).let { listOf(it.said, it.tools) })
        // Read while Claude is at work, it's no message of the user's.
        thread.saved(JSONObject("""{"type":"attachment","uuid":"7","timestamp":"2026-12-03T10:02:00.000Z","attachment":{"type":"queued_command","prompt":"Another Claude session sent a message:","origin":{"kind":"peer","from":"a3","handback":true,"handbackReportText":"Ещё раз"}}}"""), "")
        assertEquals(4, items.size)
        assertEquals("Ещё раз", agent(0).said)
        record.writeText(line("user", "Проверь", 1) + line("assistant", use("s1", "Read", JSONObject().put("file_path", "/root/log.txt")), 2) + line("assistant", use("s2", "SubagentHandback", JSONObject().put("message", "Отчёт **целиком**")), 3))
        assertEquals("Отчёт **целиком**", dev.omalauncher.chat.agentWork(record, "").report)
        assertEquals("Готово всё", dev.omalauncher.chat.reportStart("**Готово** всё"))
        assertEquals("Только заголовок", dev.omalauncher.chat.reportStart("# Только заголовок"))
        File(own, "agent-y1.jsonl").writeText(line("user", "Проверь", 1) + line("assistant", use("s1", "Read", JSONObject().put("file_path", "/root/log.txt")), 2) + line("assistant", use("s2", "SubagentHandback", JSONObject().put("message", (1..24).joinToString("\n") { "- Проверка $it прошла, замечаний нет" })), 3))
        shot("104-agent-long", long = true) { Over { dev.omalauncher.ui.chat.AgentSheet(store, s, "y1", {}) {} } }
    }

    private fun woke() {
        fun notice(
            id: String,
            how: String,
            about: String,
        ) = "<task-notification>\n<task-id>$id</task-id>\n<status>$how</status>\n<summary>Background command \"$about\" $how (exit code 0)</summary>\n</task-notification>"

        fun began(
            id: String,
            name: String,
        ) = "Command running in background with ID: $id. Output is being written to: /root/tasks/$id.output. You will be notified when it completes."
        chat(id(7), "Новая версия", 1) {
            user("Собери новую версию", 30)
            tool("w1", "Bash", JSONObject().put("command", "./build").put("description", "Запустить сборку"), 29)
            result("w1", began("b1x", "build"), 29)
            say("Сборка идёт, обычно 7 минут. Вот что в ней: список чатов и уведомления.", 28)
            user(notice("b1x", "completed", "Жду сборку новой версии"), 20)
            tool("w2", "Bash", JSONObject().put("command", "cat version").put("description", "Посмотреть номер"), 20)
            result("w2", "102", 20)
            say("Готова версия **1.15.0.102**, можно обновляться.\n\n![Снимок](/root/claude/shot.png)", 19)
            user(notice("b2x", "failed", "Загружаю снимки"), 18)
            user(notice("b3x", "stopped", "Слежу за журналом"), 18)
            say("Это закончилась старая загрузка, делать ничего не нужно.", 18)
            // Told when the chat was opened anew, and nothing came of it.
            user(notice("b4x", "stopped", "Старое"), 3)
            user("Обновился", 2)
            tool("w3", "Bash", JSONObject().put("command", "./wait").put("description", "Дождаться проверки"), 2)
            result("w3", began("b5x", "wait"), 2)
            say("Жду проверку.", 1)
        }
        store.refresh()
        settle { store.saved.size == 6 }
        store.openSaved(store.saved.first { it.id == id(7) })
        val s = store.current!!
        settle { s.items.size > 2 }
        val woke = s.items.filterIsInstance<ChatItem.Woke>()
        assertEquals(listOf(listOf("Жду сборку новой версии"), listOf("Загружаю снимки", "Слежу за журналом")), woke.map { w -> w.ended.map { it.about } })
        assertEquals(2, s.items.count { it is ChatItem.User })
        val rows = dev.omalauncher.ui.chat.TurnRows().of(s.items.toList(), false)
        val ones = rows.filterIsInstance<dev.omalauncher.ui.chat.TurnRow.One>()
        assertEquals(4, ones.count { it.answer })
        assertEquals(setOf("/root/claude/shot.png"), ones.last { it.answer && it.asked == (s.items.first() as ChatItem.User).uuid }.seen)
        shot("90-woke") { App() }

        // As it comes.
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(7)}","permissionMode":"auto"}"""))
        s.read(JSONObject("""{"type":"system","subtype":"background_tasks_changed","tasks":[{"task_id":"b5x","description":"Жду проверку на сервере"}]}"""))
        val out = File(context.filesDir, "arch/root/tasks").apply { mkdirs() }
        File(out, "b5x.output").writeText("> Task :app:compile\n  1%\r 50%\r100%\n\u001b[32mBUILD\u001b[0m идёт\n")
        val task = s.tasks.single()
        assertEquals("> Task :app:compile\n100%\nBUILD идёт", dev.omalauncher.chat.lastWords(File(out, "b5x.output")))
        store.show(null)
        shot("92-list-waits") { App() }
        store.show(s)
        shot("91-behind", long = true) { Over { dev.omalauncher.ui.chat.TaskSheet(store, s, task) {} } }
        s.read(JSONObject("""{"type":"system","subtype":"background_tasks_changed","tasks":[]}"""))
        s.read(JSONObject().put("type", "system").put("subtype", "task_notification").put("task_id", "b5x").put("status", "completed").put("summary", "Background command \"Жду проверку на сервере\" completed (exit code 0)"))
        assertEquals(2, s.items.count { it is ChatItem.Woke })
        stream(s, """{"type":"message_start"}""")
        assertEquals("Жду проверку на сервере", (s.items.last() as ChatItem.Woke).ended.single().about)
        stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
        stream(s, """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Проверка прошла."}}""")
        s.read(JSONObject("""{"type":"result","result":"Проверка прошла."}"""))
        assertEquals(3, s.items.count { it is ChatItem.Woke })
        // One that's read while Claude works is no reason to go on.
        s.read(JSONObject().put("type", "system").put("subtype", "task_notification").put("task_id", "b6x").put("status", "completed").put("summary", "x"))
        stream(s, """{"type":"message_start"}""")
        s.read(JSONObject().put("type", "system").put("subtype", "task_notification").put("task_id", "b7x").put("status", "completed").put("summary", "y"))
        stream(s, """{"type":"message_start"}""")
        s.read(JSONObject("""{"type":"result","result":""}"""))
        assertEquals(3, s.items.count { it is ChatItem.Woke })
        // A new chat from an answer knows nothing of what came by itself after it.
        store.branch(s, s.items.first { it is ChatItem.Reply })
        assertEquals(0, store.current!!.items.count { it is ChatItem.Woke })
    }

    /** The launcher went while chats worked: for its update they go on by themselves, otherwise it's the user's to say. */
    private fun updated() {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()
        val me = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName)
        val was = me.lastUpdateTime

        fun again(): ChatStore {
            context
                .getSharedPreferences("chat", Context.MODE_PRIVATE)
                .edit()
                .putStringSet("working", setOf(id(2)))
                .putString("behind", JSONObject().put(id(3), "Жду сборку").toString())
                .putString("queued:" + id(2), JSONArray(listOf("И проверь размер")).toString())
                .putString("draft:" + id(2), "Черновик")
                .commit()
            return ChatStore(context, Proot(context, launcherBinds(context))).also { it.tellCut() }
        }

        fun said(s: ChatSession) = s.items.filterIsInstance<ChatItem.User>().map { it.text }
        val go = context.getString(R.string.chat_updated_message)
        me.lastUpdateTime = System.currentTimeMillis()
        val after = again()
        settle { after.open.size == 2 && after.open.all { said(it).any { w -> w.startsWith(go) } || it.items.any { i -> i is ChatItem.Note } } }
        val two = after.open.first { it.id == id(2) }
        println("updated: " + after.open.map { said(it) + it.queued.map { q -> q.message } + it.draft.text })
        assertTrue(go in said(two))
        // Claude isn't told by itself of what was in the background.
        val third = after.open.first { it.id == id(3) }
        assertTrue("${said(third)}", said(third).any { it.startsWith(go) && "Жду сборку" in it })
        val all = said(two) + two.queued.map { it.message } + two.draft.text.toString()
        assertEquals("$all", 1, all.count { "И проверь размер" in it })
        assertTrue("$all", "Черновик" in two.draft.text)
        assertEquals(0, nm.activeNotifications.size)
        after.open.forEach { it.end() }

        me.lastUpdateTime = 1
        val gone = again()
        // With what they're both under.
        settle { nm.activeNotifications.size == 3 }
        assertEquals(emptyList<String?>(), gone.open.map { it.id })
        assertEquals(setOf(id(2), id(3)), gone.cut)
        gone.refresh()
        settle { gone.saved.size == 5 }
        val kept = store
        store = gone
        store.shown = true
        gone.openSaved(gone.saved.first { it.id == id(3) })
        val three = gone.current!!
        // Fork: Claude hears it was cut off with the next words, which the chat shows without that.
        assertTrue(three.cutOff)
        assertEquals("Привет", (dev.omalauncher.chat.CUT_WORDS + "Привет").replace(ChatThread.CUT_NOTE, ""))
        settle { three.items.lastOrNull() is ChatItem.Note }
        assertTrue((three.items.last() as ChatItem.Note).let { it.canContinue && "Жду сборку" in it.text })
        shot("93-behind-lost") { App() }
        gone.openSaved(gone.saved.first { it.id == id(2) })
        assertEquals("И проверь размер\n\nЧерновик", gone.current!!.draft.text.toString())
        store = kept
        me.lastUpdateTime = was
        nm.cancelAll()
    }

    private fun recent() {
        opened()

        fun photo(
            n: Int,
            color: Int,
        ) = dev.omalauncher.ui.chat.RecentPhoto(android.net.Uri.parse("content://media/$n"), now - n * 60_000L, android.graphics.Bitmap.createBitmap(90, 200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.asImageBitmap())
        val photos = listOf(0xFF4C3A38, 0xFF305070, 0xFF3F6B45, 0xFF7A5C2E, 0xFF5B3F73, 0xFF2F5F66).mapIndexed { i, c -> photo(i, c.toInt()) }
        val sheet: @Composable () -> Unit = {
            dev.omalauncher.ui.chat.Sheet(context.getString(R.string.chat_attach), {}) {
                dev.omalauncher.ui.chat.RecentRow(photos, {}) {
                    dev.omalauncher.ui.chat.Action(context.getString(R.string.chat_attach_photos), icon = dev.omalauncher.ui.chat.ChatIcons.Photo) {}
                    dev.omalauncher.ui.chat.Action(context.getString(R.string.chat_attach_camera), icon = dev.omalauncher.ui.chat.ChatIcons.Camera) {}
                    dev.omalauncher.ui.chat.Action(context.getString(R.string.chat_attach_files), icon = dev.omalauncher.ui.chat.ChatIcons.File) {}
                }
            }
        }
        shot("94-recent", long = true) { Over(sheet) }
        shot("95-recent-chosen", Touch(400f, 1610f), long = true) { Over(sheet) }
    }

    private fun menu() = shot("18-menu", FIRST) { App() }

    private fun limitOut() {
        val s = working()
        val until = now + 3 * 3_600_000L
        s.read(JSONObject("""{"type":"rate_limit_event","rate_limit_info":{"status":"rejected","resetsAt":${until / 1000},"rateLimitType":"five_hour"}}"""))
        val words = """{"type":"assistant","error":"rate_limit","message":{"content":[{"type":"text","text":"You've hit your session limit · resets 6pm (Asia/Tashkent)"}]}}"""
        s.read(JSONObject(words))
        s.read(JSONObject("""{"type":"result","is_error":true,"result":"You've hit your session limit · resets 6pm (Asia/Tashkent)"}"""))
        val note = s.items.last() as ChatItem.Note
        assertTrue(note.text, note.until == until / 1000 * 1000 && note.text.startsWith(context.getString(R.string.chat_limit_5h)))
        shot("77-limit-out") { App() }
        println("limit: " + note.text + " / " + dev.omalauncher.chat.soon(context, now + 50 * 3_600_000L))
        store.schedule.goOnAt(s, note.until)
        val plan = store.schedule.goOnOf(WORK)!!
        assertEquals(WORK, plan.chat)
        val next = store.schedule.nextOf(plan)!!.toInstant().toEpochMilli()
        assertTrue(next - note.until in 1..60_000)
        shot("78-limit-planned") { App() }
        // The user goes on before that.
        s.sendWords("Я сам")
        assertNull(store.schedule.goOnOf(WORK))
        settle { !s.busy }
    }

    private fun filled() {
        val file = store.saved.first { it.id == WORK }.file
        val usage = """{"input_tokens":2,"cache_creation_input_tokens":12000,"cache_read_input_tokens":187998,"output_tokens":0}"""
        val line = file.readLines().last { "\"type\":\"assistant\"" in it }
        file.appendText(JSONObject(line).put("parentUuid", JSONObject(line).getString("uuid")).put("uuid", "context-1").apply { getJSONObject("message").put("model", "claude-opus-5-5").put("usage", JSONObject(usage)) }.toString() + "\n")
        store.learnRoom("claude-opus-5-5[1m]", 1_000_000, ChatWho.Claude)
        store.refresh()
        val s = opened()
        settle { s.context100 == 20 }
        assertEquals(200_000, s.contextTokens)
        shot("79-context", LIMITS) { App() }
        // And with what, as Claude Code tells it.
        s.fill =
            ChatFill.of(
                JSONObject(
                    """{"categories":[{"id":"system_prompt","tokens":3100,"kind":"used"},{"id":"system_tools","tokens":5000,"kind":"used"},{"id":"mcp_tools","tokens":700,"kind":"used"},
                    {"id":"mcp_instructions","tokens":3400,"kind":"used"},{"id":"mcp_tools_deferred","tokens":244000,"kind":"deferred"},{"id":"memory_files","tokens":4690,"kind":"used"},
                    {"id":"skills","tokens":7550,"kind":"used"},{"id":"messages","tokens":175560,"kind":"used"},{"id":"something_new","tokens":300,"kind":"used"},{"id":"free_space","tokens":800000,"kind":"free"}],
                    "memoryFiles":[{"path":"/root/.claude/CLAUDE.md","tokens":630},{"path":"/root/.claude/projects/-root-claude/memory/MEMORY.md","tokens":4060}],
                    "mcpTools":[{"name":"mcp__claude_ai_Notes__read","serverName":"claude_ai_Notes","tokens":700,"isLoaded":true},{"name":"mcp__claude_ai_Mail__send","serverName":"claude_ai_Mail","tokens":900,"isLoaded":false}],
                    "mcpInstructions":[{"serverName":"claude.ai Notes","tokens":2900},{"serverName":"claude.ai Mail","tokens":500}],
                    "skills":{"skillFrontmatter":[{"name":"pdf","tokens":250},{"name":"weather","path":"/root/.claude/skills/weather/SKILL.md","tokens":7300}]}}""",
                ),
            )
        assertEquals(listOf(ChatFill.What.Talk, ChatFill.What.Itself, ChatFill.What.Skills, ChatFill.What.Rules, ChatFill.What.Connectors, ChatFill.What.Rest), s.fill.map { it.what })
        assertEquals(listOf("Notes" to 3600, "Mail" to 500), s.fill.first { it.what == ChatFill.What.Connectors }.parts.map { it.name to it.tokens })
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Отступы в виджете погоды")
            screen.press("Контекст")
            screen.shows("20%, 200 тыс. из 1 млн токенов")
            screen.shows("176 тыс.")
            screen.picture("224-context-fill")
            screen.press("Правила и память")
            screen.shows("~/.claude/CLAUDE.md")
            screen.picture("225-context-fill-open")
            assertEquals(emptyList<String>(), screen.nameless())
        }
        // Since it was compacted there's less.
        assertEquals(17_000, ChatThread.filled(listOf(line, """{"type":"system","subtype":"compact_boundary","compactMetadata":{"postTokens":17000}}"""))!!.first)
        // What Claude said last is in the list.
        assertTrue(store.saved.first { it.id == id(2) }.last, store.saved.first { it.id == id(2) }.last.startsWith("Вижу"))
        assertFalse(store.commands.any { it.name == "color" })
    }

    private fun aloud() {
        assertEquals(
            listOf("Готово", "Версия 92, смотри сборку.", "Где, Стало", "Края, 16", "первое"),
            ChatReader.aloud("## Готово\n\nВерсия **92**, смотри [сборку](https://a.b/c).\n\n| Где | Стало |\n|---|---|\n| Края | 16 |\n\n```sh\nls\n```\n---\n- первое\nhttps://a.b/c"),
        )
        assertTrue(ChatReader.aloud("Слово и ещё. ".repeat(900)).all { it.length <= 1501 })
        chat(id(9), "Длинный ответ", 1) {
            user("Расскажи подробно", 3)
            say((1..30).joinToString("\n\n") { "Абзац $it: длинный ответ читают с начала, а показан его конец." }, 1)
        }
        store.refresh()
        settle { store.saved.any { it.id == id(9) } }
        store.openSaved(store.saved.first { it.id == id(9) })
        settle { store.current!!.items.size == 2 }
        shot("80-long-answer") { App() }
        shot("81-long-answer-start", Touch(915f, 1718f)) { App() }
    }

    private fun queue() {
        val s = working()
        s.queued += ChatQueued("q1", "Лучше сделай совсем другой виджет, с календарём")
        shot("19-queue", QUEUED) { App() }
    }

    private fun commands() {
        val s = opened()
        s.draft.edit { append("/co") }
        shot("14-commands") { App() }
    }

    private fun cutOff() {
        chat(id(6), "Прерванный чат", 1) {
            user("Собери новую версию", 3)
            tool("c1", "Bash", JSONObject().put("command", "make").put("description", "Собрать"), 2)
        }
        store.refresh()
        settle { store.saved.size == 6 }
        store.openSaved(store.saved.first { it.id == id(6) })
        settle { store.current!!.items.size > 2 }
        shot("15-cut-off") { App() }
        val s = store.current!!
        s.items += ChatItem.Note(-5, context.getString(R.string.chat_killed) + "\n\n" + context.getString(R.string.chat_killed_crowded), error = true, canContinue = true, crowded = true)
        shot("75-crowded") { App() }
        // Killed by Android it goes on by itself, once.
        s.items.removeAt(s.items.lastIndex)
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(6)}","permissionMode":"auto"}"""))
        stream(s, """{"type":"message_start"}""")
        assertTrue(s.busy)

        fun goOns() = s.items.count { it is ChatItem.User && it.text == context.getString(R.string.chat_continue_message) }
        assertTrue("MCP_CONNECTION_NONBLOCKING=false" in s.command() && "\${MCP_TIMEOUT:-8000}" in s.command())
        s.ended(137, "")
        assertTrue(s.items.any { it is ChatItem.Note && !it.canContinue && it.text.startsWith(context.getString(R.string.chat_killed_goes_on)) })
        shot("76-goes-on") { App() }
        settle { goOns() == 1 }
        settle { !s.busy }
        stream(s, """{"type":"message_start"}""")
        s.ended(137, "")
        assertTrue((s.items.last() as ChatItem.Note).canContinue)
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000)) }
        assertEquals(1, goOns())
        // A start with nothing said leaves the chat where it was in the list.
        val file = store.saved.first { it.id == id(6) }.file
        val at = store.saved.first { it.id == id(6) }.at
        file.appendText("""{"type":"mode","mode":"normal","sessionId":"${id(6)}"}""" + "\n")
        file.setLastModified(now + 60_000L)
        store.refresh()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(20)
        }
        assertEquals(at, store.saved.first { it.id == id(6) }.at)
    }

    @Composable
    private fun Over(sheet: @Composable () -> Unit) =
        Box(Modifier.fillMaxSize()) {
            App()
            androidx.compose.runtime.CompositionLocalProvider(dev.omalauncher.ui.chat.LocalStore provides store) { sheet() }
        }

    private fun changed() {
        val s = opened()
        shot("20-changes") { Over { Changes(store, s, s.items.filterIsInstance<ChatItem.User>().first().uuid) {} } }
    }

    private fun message() {
        val s = opened()
        val item = s.items.filterIsInstance<ChatItem.User>().last()
        assertTrue("no id to go back to", item.uuid.isNotEmpty() && item.after != null)
        shot("21-message") { Over { MessageMenu(s, item, {}, {}, {}, {}) {} } }
    }

    private fun editing() {
        val s = opened()
        s.edit(s.items.filterIsInstance<ChatItem.User>().first())
        shot("22-editing") { App() }
    }

    /** A message that answers another, or some words of it, on its whole way. */
    private fun quotes() {
        val part = ChatQuote.of("было 28, стало 36", own = false, part = true)!!
        val said = part.before("А на узкой?")
        assertEquals("В ответ на слова из твоего сообщения:\n> было 28, стало 36\n\nА на узкой?", said)
        assertEquals(part to "А на узкой?", ChatQuote.split(said))
        val lines = ChatQuote.of("- раз  \n\n\n\n> два\n\n", own = true)!!
        assertEquals("- раз\n\n> два", lines.text)
        assertEquals(lines to "", ChatQuote.split(lines.before("")))
        assertEquals(lines to "> своё", ChatQuote.split(lines.before("> своё")))
        assertEquals(null to "> просто цитата", ChatQuote.split("> просто цитата"))
        assertEquals("А на узкой?", ChatQuote.without(said + ChatThread.FILES_MARK + "/root/a.png"))
        assertEquals("А на узкой?", ChatThread.ownWords(said))
        assertEquals("", ChatThread.ownWords(said.take(50)))
        assertNull(ChatQuote.of(" \n ", own = true))
        val long = ChatQuote.of("слово ".repeat(200), own = false)!!
        assertTrue(long.text, long.text.length <= 301 && long.text.endsWith("слово…"))
        assertEquals("стало крупнее", ChatQuote.of("- да\n2. стало крупнее", own = false)!!.mark)
        assertEquals("/compact\n\n" + part.before(""), ChatQuote.said(part, "/compact"))
        assertEquals(part.before("/root/a.txt посмотри"), ChatQuote.said(part, "/root/a.txt посмотри"))
        assertEquals("Вступление\n- раз\n- два\n3. три", chosenWords(listOf("Вступление", "•", "раз", "•", "два", "", "3.", "три")))

        // Where it's from goes with it, and comes back out of it.
        val at = java.util.Calendar.getInstance().apply { set(2026, 11, 4, 12, 20, 0) }.timeInMillis
        val around = "Что проверить:\n\n1. Готово.\n2. Не готово."
        val placed = ChatQuote.of("Готово.", own = false, part = true, at = at, around = around)!!
        assertEquals(
            "В ответ на слова из твоего сообщения:\n> Готово.\nСообщение от 04.12.2026, 12:20, это место в нём:\n| Что проверить:\n|\n| 1. Готово.\n| 2. Не готово.\n\nТочно?",
            placed.before("Точно?"),
        )
        for (one in listOf(placed, placed.copy(from = ""), placed.copy(around = ""), placed.copy(from = "", around = ""), ChatQuote.of("Готово.", own = true, at = at)!!)) {
            for (words in listOf("Точно?", "", "| таблица", "> своё\n\n| и ещё")) assertEquals(one to words, ChatQuote.split(one.before(words)))
            val whole = one.before("Точно?")
            for (n in 0 until whole.length - 8) assertFalse(whole.take(n), n > 45 && ChatThread.ownWords(whole.take(n)).isNotBlank())
        }
        assertEquals("", ChatQuote.of("Готово.", own = false, part = true, around = " Готово.\n")!!.around)

        val list = listOf("Что проверить:", "1.", "Готово.", "2.", "Не Готово.", "Остальное я уже посмотрел на снимках, там всё ровно, и на телефоне тоже, в светлой теме и в тёмной, на узком экране и на широком.")
        assertEquals(list.last(), placeOf(list, listOf("ровно"), list.last().indexOf("ровно")))
        assertTrue(placeOf(list, listOf("Готово."), 3).let { "2. Не Готово." in it && "Что проверить" !in it.lines().last() })
        assertEquals("- раз и ещё много слов, чтобы этого одного хватило: ${"слово ".repeat(20)}", placeOf(listOf("до", "•", "раз и ещё много слов, чтобы этого одного хватило: ${"слово ".repeat(20)}", "после"), listOf("раз"), 0))
        val huge = "слово ".repeat(1000)
        assertTrue(placeOf(listOf(huge), listOf("слово"), 3000).let { it.length in 900..902 && it.startsWith("…") && it.endsWith("…") })
        assertEquals("мало", placeOf(listOf(huge, "мало", huge), listOf("мал"), 0))
        assertEquals("", placeOf(listOf("а"), listOf("б"), 0))

        val answer = "Сделал: было 28, стало 36. Виджет уже обновился на главном экране."
        val written = "А на узкой плитке поместится?"
        val own = ChatQuote("Отлично, а температуру сделай крупнее", own = true)
        val nameless = ArrayList<String>()
        val s = opened()
        fun ChatQuote?.bare() = this?.copy(from = "", around = "")
        assertEquals(ChatQuote(answer, own = false), quoteOf(s.items.last()).bare())
        assertEquals(ChatQuote.time((s.items.last() as ChatItem.Reply).at), quoteOf(s.items.last())!!.from)
        LiveScreen(context, out).use { screen ->
            screen.show(keyboard = 290) { App() }
            // The whole answer.
            screen.press("Ответить")
            assertEquals(ChatQuote(answer, own = false), s.quote.bare())
            screen.type(written)
            screen.shows("Убрать цитату")
            nameless += screen.nameless()
            screen.picture("201-quote-answer")
            // There's no Claude here to take it: all of it is in the field again.
            val sent = s.said
            screen.press("Отправить")
            assertEquals(sent + 1, s.said)
            settle { !s.busy }
            screen.pass()
            assertEquals(written, s.draft.text.toString())
            assertEquals(ChatQuote(answer, own = false), s.quote.bare())
            screen.press("Убрать цитату")
            assertNull(s.quote)
            assertEquals(written, s.draft.text.toString())

            // Some words of it.
            val menu = screen.choose("Сделал: было 28")
            screen.picture("202-quote-chosen")
            assertEquals(menu.toString(), "Ответить", menu.firstOrNull())
            assertEquals("and the usual ones: $menu", 3, menu.size)
            screen.pick("Ответить")
            assertEquals(ChatQuote("Сделал", own = false, part = true), s.quote.bare())
            assertEquals(answer, s.quote!!.around)

            // Pulled a little it's only looked at.
            s.quote = null
            screen.pull("Отлично, а температуру", 0.1f)
            assertNull(s.quote)
            screen.pull("Отлично, а температуру", 0.4f) { screen.picture("207-quote-pull") }
            assertEquals(own, s.quote.bare())
            screen.picture("203-quote-own")
        }
        // Kept while the chat is closed, and in the list it's the draft's own words that are seen.
        store.show(null)
        assertEquals(written, dev.omalauncher.ui.chat.draftWords(store.drafts[WORK]))
        store.open.clear()
        val again = opened()
        assertEquals(written, again.draft.text.toString())
        assertEquals(own, again.quote.bare())
        again.rewrite("")
        assertNull(again.quote)
        store.show(null)

        val marks = "2. Значки в «Подключениях» одной формы."
        chat(id(8), "Ответы на части", 1) {
            user("Что проверить после обновления?", 30)
            say("Проверь два места:\n\n1. Картинка под ответом должна **пропасть**.\n$marks\n\n" + "Остальное я уже посмотрел на снимках, там всё ровно.\n\n".repeat(12), 29)
            for (n in 1..8) {
                user("Вопрос $n", 28 - n)
                say("Ответ $n", 28 - n)
            }
            user(ChatQuote(marks, own = false, part = true).before("Да, теперь ровные"), 3)
            say("Хорошо.", 3)
            user(ChatQuote("Что проверить после обновления?", own = true).before("Напомни ещё раз"), 2)
            say("Картинку и значки.", 2)
        }
        store.refresh()
        settle { store.saved.size == 6 }
        store.openSaved(store.saved.first { it.id == id(8) })
        val quoted = store.current!!
        settle { quoted.items.isNotEmpty() }
        val last = quoted.items.filterIsInstance<ChatItem.User>().takeLast(2)
        assertEquals(listOf("Да, теперь ровные", "Напомни ещё раз"), last.map { it.text })
        assertEquals(listOf(false, true), last.map { it.quote!!.own })
        Palette.apply(LIGHT)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("204-quoted-light")
        }
        Palette.apply(DARK)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("205-quoted")
            nameless += screen.nameless()
            // To where it was said.
            screen.press("2. Значки")
            screen.pass(30)
            screen.shows("должна пропасть")
            screen.picture("206-quote-place")
            settle {
                screen.pass(5)
                quoted.find == null
            }
            // All of a message, and only a word of one.
            quoted.find = ChatFind("Проверь два места", ChatQuote("Проверь два места:", own = false))
            screen.pass(30)
            screen.picture("208-quote-place-whole")
            quoted.find = ChatFind("под ответом", ChatQuote("под ответом должна пропасть", own = false, part = true))
            screen.pass(30)
            screen.picture("209-quote-place-words")
            quoted.find = ChatFind("Что проверить", ChatQuote("Что проверить после обновления?", own = true))
            screen.pass(30)
            screen.picture("210-quote-place-own")
        }
        // The same words are said again later: what's around them, or their time, tells which are meant.
        val items = quoted.items.toList()
        val replies = items.filterIsInstance<ChatItem.Reply>()
        val known = HashMap<Long, Pair<ChatItem, List<String>>>()

        fun meant(quote: ChatQuote) = placeOf(quote, items, find(items, quote.mark, known), known)?.key
        assertEquals(replies.last().key, meant(ChatQuote("значки", own = false, part = true)))
        assertEquals(replies.first().key, meant(ChatQuote("значки", own = false, part = true, around = marks)))
        assertNull(meant(ChatQuote("значки", own = false, part = true, around = "Такого здесь нет")))
        assertEquals(replies[3].key, meant(ChatQuote("Ответ", own = false, from = ChatQuote.time(replies[3].at))))
        // Changed, it still answers the same.
        quoted.edit(last[0])
        assertEquals(last[0].quote, quoted.quote)
        quoted.stopEditing()
        assertNull(quoted.quote)
        assertEquals(emptyList<String>(), nameless)
    }

    private fun mention() {
        val dir = File(context.filesDir, "arch/root/claude/widgets").apply { mkdirs() }
        for (n in listOf("weather.owl", "music.owl", "README.md")) File(dir, n).writeText("x")
        val s = opened()
        s.draft.edit { append("Посмотри @we") }
        shot("23-mention") { App() }
    }

    private fun large() {
        opened()
        store.textScale = 1.15f
        shot("24-large") { App() }
    }

    /** What was said before a message was written anew isn't shown, and what stayed is. */
    private fun rewritten() {
        fun line(
            type: String,
            id: String,
            parent: String?,
            text: String,
        ) = JSONObject().put("type", type).put("uuid", id).put("parentUuid", parent ?: JSONObject.NULL).put("message", JSONObject().put("content", if (type == "user") text else JSONArray().put(JSONObject().put("type", "text").put("text", text)))).toString()
        val lines = listOf(line("user", "u1", null, "раз"), line("assistant", "a1", "u1", "ответ один"), line("user", "u2", "a1", "старое"), line("assistant", "a2", "u2", "старый ответ"), line("user", "u3", "a1", "новое"), line("assistant", "a3", "u3", "новый ответ"))
        assertEquals(setOf(2, 3), ChatThread.rewritten(lines.map { JSONObject(it) }).first)
        assertEquals(emptySet<Int>(), ChatThread.rewritten(lines.take(4).map { JSONObject(it) }).first)
        val file = File(context.filesDir, "t.jsonl").apply { writeText(lines.joinToString("\n", postfix = "\n")) }
        val shown = ChatThread.page(file, "").items.map { (it as? ChatItem.User)?.text ?: (it as ChatItem.Reply).text }
        assertEquals(listOf("раз", "ответ один", "новое", "новый ответ"), shown)
        // What Claude Code sent is passed over, wherever it is.
        val sent = JSONObject().put("type", "api-request-blob").put("message", JSONObject().put("role", "user").put("content", "x".repeat(600_000))).toString()
        assertTrue(sent.startsWith("{\"type\":\"api-request"))
        file.writeText((listOf(sent) + lines.flatMap { listOf(it, sent) }).joinToString("\n", postfix = "\n"))
        assertEquals(shown, ChatThread.page(file, "").items.map { (it as? ChatItem.User)?.text ?: (it as ChatItem.Reply).text })
    }

    /** A long chat full of pictures comes in parts, all of it and nothing twice. */
    private fun earlier() {
        val picture = "A".repeat(1_500_000)
        chat(id(8), "Длинный чат", 1) {
            for (n in 1..40) {
                user("Вопрос $n", 100 - n)
                tool("p$n", "Read", JSONObject().put("file_path", "/root/$n.png"), 100 - n)
                if (n % 3 == 0) picture("p$n", picture, 100 - n) else result("p$n", "ok", 100 - n)
                say("Ответ $n", 100 - n)
            }
        }
        store.refresh()
        settle { store.saved.size == 6 }
        val chat = store.saved.first { it.id == id(8) }
        assertEquals("Длинный чат", chat.title)
        println("earlier: " + chat.file.length() / 1_000_000 + " MB")
        store.openSaved(chat)
        val s = store.current!!
        settle { s.items.isNotEmpty() }

        fun asked() = s.items.filterIsInstance<ChatItem.User>().map { it.text }
        // The last few are there at once, the rest comes by itself.
        assertEquals((38..40).map { "Вопрос $it" }, asked())
        assertTrue("can't be written anew in its place", (s.items.first() as ChatItem.User).after != null)
        // While it works, too.
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(8)}"}"""))
        stream(s, """{"type":"message_start"}""")
        settle {
            s.loadEarlier()
            !s.hasEarlier
        }
        assertEquals((1..40).map { "Вопрос $it" }, asked())
        assertEquals(s.items.size, s.items.mapTo(HashSet()) { it.key }.size)
        assertEquals(40, s.items.filterIsInstance<ChatItem.Tools>().count { it.steps.single().result != null })
        assertEquals(null, (s.items.first() as ChatItem.User).after)
    }

    private fun search() {
        store.search("ПРИЛИПАЕТ")
        settle { !store.searching }
        assertEquals(setOf(WORK), store.hits.keys)
        println("search: " + store.hits.values)
    }

    /** All that was done for a message goes, by whatever it was done, and comes back. */
    /** What was only read isn't kept in memory; what's at work, or has words not sent, is. */
    private fun letGo() {
        val blank = JSONObject().put("note", "Список").put("text", "")
        assertEquals("note: Список", dev.omalauncher.chat.toolDetail("mcp__x__write", blank))
        assertEquals(listOf("note: Список", "text:"), dev.omalauncher.chat.toolDetail("mcp__x__write", blank, asked = true).lines().map { it.trim() }.sorted())
        store.show(null)
        store.openSaved(store.saved.first { it.id == id(4) })
        val read = store.current!!
        settle { !read.loading }
        assertTrue(read.atRest)
        store.show(null)
        assertTrue("a chat only read stayed", read !in store.open)
        store.openSaved(store.saved.first { it.id == id(5) })
        val written = store.current!!
        settle { !written.loading }
        written.draft.edit { append("не отправлено") }
        store.show(null)
        assertTrue("words not sent went", written in store.open)
        written.draft.edit { replace(0, length, "") }
        store.show(null)
    }

    private fun undo() {
        val home = File(context.filesDir, "undo-home").apply { deleteRecursively() }
        val kept = File(context.filesDir, "undo-kept").apply { deleteRecursively() }
        val old = now - 3_600_000

        fun put(
            path: String,
            text: String,
        ) = File(home, path).apply {
            parentFile!!.mkdirs()
            writeText(text)
        }
        for ((path, text) in listOf("a.txt" to "one", "b.txt" to "two", "run.sh" to "x", "repo/.git/HEAD" to "ref: refs/heads/main", "repo/.git/refs/heads/main" to "c1", "repo/.git/index" to "i1", "repo/f.txt" to "f")) put(path, text).setLastModified(old)
        File(home, "run.sh").setExecutable(true)
        java.nio.file.Files.createSymbolicLink(File(home, "link").toPath(), File("a.txt").toPath())
        val undo = ChatUndo({ listOf("/root" to home) }, kept)

        fun begin(id: String) {
            var sent = false
            undo.begin(this, id, false) { sent = true }
            settle { sent }
        }

        fun since(vararg ids: String): List<ChatUndone> {
            var found: List<ChatUndone>? = null
            undo.since(ids.toSet(), false) { list, whole ->
                assertTrue("not all known", whole)
                found = list
            }
            settle { found != null }
            return found!!
        }

        fun tree() = home.walkTopDown().filter { !it.isDirectory }.associate { it.relativeTo(home).path to it.readText() }
        val was = tree()
        begin("m1")
        assertEquals(emptyList<ChatUndone>(), since("m1"))
        begin("m2")
        put("a.txt", "ONE")
        File(home, "b.txt").delete()
        File(home, "run.sh").delete()
        File(home, "link").delete()
        put("new/deep/c.txt", "three")
        put("new/node_modules/lib.js", "lib")
        put("repo/.git/refs/heads/main", "c2")
        put("repo/.git/index", "i2")
        undo.end(this, false)
        val found = since("m2")
        println("undo: " + found.joinToString { it.path + " " + it.what })
        assertEquals(setOf("a.txt", "b.txt", "run.sh", "link", "new/deep/c.txt", "new/node_modules", "repo/.git/refs/heads/main", "repo/.git/index"), found.mapTo(HashSet()) { it.path.removePrefix("/root/") })
        assertTrue(found.none { it.later || it.shared || it.lost })
        assertEquals(1, ChatUndo.grouped(found).count { it.first.what == ChatUndone.What.Commits && it.second.size == 2 })
        assertEquals(found.size, since("m1", "m2").size)
        val did = tree()
        var token = ""
        undo.back(setOf("m2"), found.mapTo(HashSet()) { it.path }, false) { _, t -> token = t }
        settle { token.isNotEmpty() }
        assertEquals(was, tree())
        assertTrue("isn't a program any more", File(home, "run.sh").canExecute())
        assertTrue("an empty folder stayed", !File(home, "new").exists())
        assertEquals(emptyList<ChatUndone>(), since("m2"))
        // And back again.
        val again = HashSet<String>()
        var known = false
        undo.since(setOf(token), false) { list, _ ->
            assertTrue(list.none { it.lost })
            list.mapTo(again) { it.path }
            known = true
        }
        settle { known }
        var last = ""
        undo.back(setOf(token), again, false) { _, t -> last = t }
        settle { last.isNotEmpty() }
        assertEquals(did, tree())
        // While it only waits for something in the background, what comes may be anybody's.
        begin("m2b")
        put("mine.txt", "1")
        undo.pause(this, false)
        assertEquals("what it did", 1, since("m2b").size)
        put("somebody's.png", "2")
        begin("m2b")
        put("mine too.txt", "3")
        undo.end(this, false)
        assertEquals(mapOf("mine.txt" to false, "somebody's.png" to true, "mine too.txt" to false), since("m2b").associate { it.path.removePrefix("/root/") to it.shared })
        var made: Set<String>? = null
        undo.did(setOf("m2b"), { it.endsWith("nothing") }) { list, _, _ -> made = list.mapTo(HashSet()) { it.path.removePrefix("/root/") } }
        settle { made != null }
        assertEquals(setOf("mine.txt", "mine too.txt"), made)
        val named = namedIn(listOf(ChatItem.Tools(1, listOf(dev.omalauncher.chat.ChatStep("n1", null, "python3 draw.py --out /sdcard/Download/Отчёт/", "ok"))), ChatItem.Reply(2, "Вот: ![Итог](/sdcard/Pictures/итог.png)")))
        assertEquals(listOf(true, true, false, false), listOf("/sdcard/Download/Отчёт/1/стр 2.png", "/sdcard/Pictures/итог.png", "/sdcard/Download/Мозг/R-1/чужое.png", "/sdcard/Download/чужое.png").map(named))
        // Changed by somebody else since, and read by another launcher.
        begin("m3")
        put("a.txt", "Claude's")
        undo.end(this, false)
        begin("m4")
        since("m4")
        val fresh = ChatUndo({ listOf("/root" to home) }, kept)
        var after: List<ChatUndone>? = null
        fresh.since(setOf("m3"), false) { list, whole ->
            assertTrue("forgotten", whole)
            after = list
        }
        settle { after != null }
        assertEquals(listOf("/root/a.txt"), after!!.map { it.path })
        // The launcher went between the log and the index.
        val index = File(kept, "index")
        val stale = index.readText()
        begin("m5")
        put("a.txt", "Claude's again")
        put("py/lib/x.py", "1")
        undo.end(this, false)
        since("m5")
        index.writeText(stale)
        val later = ChatUndo({ listOf("/root" to home) }, kept)

        fun ask(vararg ids: String): List<String> {
            var found: List<ChatUndone>? = null
            later.since(ids.toSet(), false) { list, _ -> found = list }
            settle { found != null }
            return found!!.map { it.path.removePrefix("/root/") + (if (it.later) " later" else "") }.sorted()
        }
        assertEquals(listOf("a.txt", "py/lib/x.py"), ask("m5"))
        // What a Python of its own holds is one thing from when it's one, and what was known of it isn't gone.
        var sent = false
        later.begin(this, "m6", false) { sent = true }
        settle { sent }
        put("py/lib/x.py", "2")
        ask("m6")
        put("py/pyvenv.cfg", "")
        put("py/lib/y.py", "3")
        assertEquals(emptyList<String>(), ask("m6"))
        File(home, "py/pyvenv.cfg").delete()
        assertEquals(listOf("py/lib/x.py"), ask("m6"))
        assertEquals("3", File(home, "py/lib/y.py").readText())
        // What was in a place it looks at from now on isn't made by Claude.
        val pictures = File(context.filesDir, "undo-pictures").apply { mkdirs() }
        File(pictures, "old.png").writeText("old")
        val wider = ChatUndo({ listOf("/root" to home, "/sdcard/Pictures" to pictures) }, kept)

        fun made(id: String): List<String> {
            var list: List<ChatUndone>? = null
            wider.since(setOf(id), false) { l, _ -> list = l }
            settle { list != null }
            return list!!.map { it.path }
        }
        var begun = false
        wider.begin(this, "m7", false) { begun = true }
        settle { begun }
        assertEquals(emptyList<String>(), made("m7"))
        File(pictures, "new.png").writeText("new")
        File(pictures, ".thumbnails").mkdirs()
        File(pictures, ".thumbnails/1.jpg").writeText("small")
        assertEquals(listOf("/sdcard/Pictures/new.png"), made("m7"))
        // A screenshot taken meanwhile isn't Linux's, and neither is its going.
        File(pictures, "Screenshot.png").apply { writeText("shot") }.setReadOnly()
        assertEquals(listOf("/sdcard/Pictures/new.png"), made("m7"))
        File(pictures, "Screenshot.png").delete()
        assertEquals(listOf("/sdcard/Pictures/new.png"), made("m7"))
        // Known as made by Claude before it was told apart.
        File(pictures, "new.png").setReadOnly()
        assertEquals(emptyList<String>(), made("m7"))
        File(pictures, "new.png").setWritable(true)
        // Folders are looked at side by side: each change is still there once, and nothing else is.
        for (i in 0 until 1200) put("many/${i % 40}/${i % 7}/$i.txt", "$i").setLastModified(old)
        File(home, "many/3/repo/.git").mkdirs()
        var ready = false
        wider.begin(this, "m8", false) { ready = true }
        settle { ready }
        for (i in 0 until 1200 step 100) put("many/${i % 40}/${i % 7}/$i.txt", "changed $i")
        File(home, "many/5").deleteRecursively()
        put("many/new/one/two/three.txt", "3")
        val many = made("m8")
        assertEquals(many.size, many.toSet().size)
        assertEquals((0 until 1200).filter { it % 100 == 0 || it % 40 == 5 }.mapTo(HashSet()) { "/root/many/${it % 40}/${it % 7}/$it.txt" } + "/root/many/new/one/two/three.txt", many.toSet())

        // A repository's copy isn't what Claude wrote: a clone, and git's own second folder of one.
        fun next(id: String) {
            var on = false
            wider.begin(this, id, false) { on = true }
            settle { on }
        }
        next("m9")
        for ((path, text) in listOf("clone/.git/HEAD" to "ref", "clone/.git/packed-refs" to "c1", "clone/a.kt" to "a", "clone/b.kt" to "b", "second/.git" to "gitdir: x", "second/a.kt" to "a", "mine/.git/HEAD" to "ref", "mine/a.kt" to "a", "bare.git/HEAD" to "ref")) put(path, text)
        next("m10")
        put("clone/a.kt", "changed")
        put("second/a.kt", "changed too")
        next("m11")
        File(home, "second").deleteRecursively()
        wider.end(this, false)
        var written: List<FileChange>? = null
        var came = emptySet<String>()
        wider.did(setOf("m9", "m10", "m11"), { true }) { list, _, brought ->
            written = list
            came = brought
        }
        settle { written != null }
        println("copies: " + written!!.map { it.path + " " + it.what + " " + it.at } + " / " + came)
        assertEquals(listOf("clone/a.kt Changed", "mine/a.kt Created", "second/a.kt Changed"), written!!.map { it.path.removePrefix("/root/") + " " + it.what })
        assertTrue("/root/clone/b.kt" in came)
        // All of it would go back all the same.
        assertTrue(made("m9").containsAll(listOf("/root/clone/a.kt", "/root/clone/b.kt", "/root/mine/a.kt")))
    }

    private fun branch() {
        val s = opened()
        val (first, second) = s.items.filterIsInstance<ChatItem.User>()
        val answer = s.items.last { it is ChatItem.Reply && it.key != s.items.last().key } as ChatItem.Reply
        shot("61-answer-menu") { Over { androidx.compose.runtime.CompositionLocalProvider(dev.omalauncher.ui.chat.LocalStore provides store) { AnswerMenu(answer, {}) {} } } }
        store.branch(s, answer)
        val b = store.current!!
        assertEquals(listOf(first.text), b.items.filterIsInstance<ChatItem.User>().map { it.text })
        assertEquals(b.items.size, b.items.mapTo(HashSet()) { it.key }.size)
        assertEquals("Ветка: " + s.title, b.title)
        shot("62-branch") { App() }
        // Left with nothing said in it, it's gone.
        store.show(null)
        assertTrue(b !in store.open)
        store.branch(s, second)
        val c = store.current!!
        assertEquals(second.text, c.draft.text.toString())
        assertEquals(1, c.items.count { it is ChatItem.User })
        store.show(null)
        assertTrue(c in store.open)
        shot("63-branch-left") { App() }
        // From its end, and a branch of that.
        store.branch(s, s.items.last { it is ChatItem.Reply })
        val d = store.current!!
        assertEquals(2, d.items.count { it is ChatItem.User })
        store.branch(d, d.items.first { it is ChatItem.Reply })
        assertEquals("Ветка: " + s.title, store.current!!.title)
        val e = store.current!!
        assertEquals(listOf(first.text), e.items.filterIsInstance<ChatItem.User>().map { it.text })
        // With the first words it has a transcript of its own: what was said up to there, and no more.
        e.draft.edit { append("А если иначе?") }
        e.send()
        settle { !e.busy }
        val own = store.transcript(e.id!!)!!
        assertTrue(e.command(), e.id!! in e.command() && "--resume-session-at" !in e.command())
        assertTrue(own.readText().let { WORK !in it && first.uuid in it && second.after!! in it && second.uuid !in it })
        val saved = ArrayList<ChatItem>()
        saved += ChatThread.page(own, "").items
        assertEquals(s.items.takeWhile { it.key != second.key }.map { it.key }, saved.map { it.key })
        store.refresh()
        settle { store.saved.any { it.id == e.id && it.title == "Ветка: " + s.title } }
        assertEquals(own.parentFile, store.transcript(WORK)!!.parentFile)
        assertTrue(own.parentFile!!.listFiles()!!.none { it.name.endsWith(".tmp") })
        // What comes before the first message is a new chat.
        store.branch(s, first)
        assertTrue(store.current!!.unused)
        assertEquals(first.text, store.current!!.draft.text.toString())
    }

    /** A message from before that can only be written anew in a new chat. */
    private fun compacted() {
        val file = store.saved.first { it.id == WORK }.file
        val s = opened()
        val (first, second) = s.items.filterIsInstance<ChatItem.User>()
        assertTrue(!ChatThread.compactedSince(file, second.after!!))
        s.edit(second)
        settle { true }
        assertTrue(!s.editingElsewhere)
        s.stopEditing()
        s.edit(first)
        assertTrue(s.editingElsewhere)
        s.stopEditing()
        file.appendText(JSONObject().put("type", "system").put("subtype", "compact_boundary").put("uuid", id(7)).put("parentUuid", JSONObject.NULL).put("sessionId", WORK).toString() + "\n")
        assertTrue(ChatThread.compactedSince(file, second.after))
        s.edit(second)
        settle { s.editingElsewhere }
        shot("68-editing-elsewhere") { App() }
        s.draft.edit { replace(0, length, "А температуру сделай мельче") }
        val was = s.items.size
        s.send()
        settle { store.current !== s && !store.current!!.busy }
        val b = store.current!!
        // There's no Claude to read it, so it's in that chat's field.
        assertEquals(listOf(first.text), b.items.filterIsInstance<ChatItem.User>().map { it.text })
        assertEquals("А температуру сделай мельче", b.draft.text.toString())
        assertEquals(was, s.items.size)
        assertTrue(second.after in store.transcript(b.id!!)!!.readText())
    }

    /** It waits for the suggestion, so it needn't change once it's seen, but not for long. */
    private fun toldWhole() {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()
        val s = opened()
        store.shown = false
        store.patience = 4_000

        fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

        fun answered() {
            stream(s, """{"type":"message_start"}""")
            s.read(JSONObject().put("type", "result").put("result", ANSWER))
        }
        answered()
        pass(1_000)
        assertEquals(0, nm.activeNotifications.size)
        s.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", "Ещё"))
        assertEquals(2, nm.activeNotifications.single().notification.actions.size)
        // None came.
        nm.cancelAll()
        answered()
        pass(3_000)
        assertEquals(0, nm.activeNotifications.size)
        pass(1_500)
        assertEquals(1, nm.activeNotifications.single().notification.actions.size)
        // Opened meanwhile, there's nothing to tell.
        nm.cancelAll()
        answered()
        store.shown = true
        store.show(null)
        store.show(s)
        pass(6_000)
        assertEquals(0, nm.activeNotifications.size)
        // What Claude waits for is told of at once.
        store.shown = false
        stream(s, """{"type":"message_start"}""")
        asks(s, "Bash", JSONObject().put("command", "ls"))
        assertEquals(1, nm.activeNotifications.size)
        nm.cancelAll()
    }

    /** The answer's notification gets what Claude suggests, and a tap on that says it. */
    private fun notified() {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()

        fun now() = nm.activeNotifications.single().notification

        fun text(n: android.app.Notification) =
            android.app.Notification.MessagingStyle.Message
                .getMessagesFromBundleArray(n.extras.getParcelableArray(android.app.Notification.EXTRA_MESSAGES))
                .single()
                .text
                .toString()

        fun answered(s: ChatSession) {
            stream(s, """{"type":"message_start"}""")
            s.read(JSONObject().put("type", "result").put("result", ANSWER))
        }

        fun suggest(
            s: ChatSession,
            words: String,
        ) = s.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", words))
        val s = opened()
        store.shown = false
        answered(s)
        assertEquals(listOf("Ответить"), now().actions.map { it.title })
        // A conversation of its own, by the chat's name.
        assertEquals(WORK, now().shortcutId)
        assertEquals(s.title, now().extras.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE).toString())
        assertEquals(listOf(s.title), context.getSystemService(android.content.pm.ShortcutManager::class.java).dynamicShortcuts.filter { it.id == WORK }.map { it.shortLabel.toString() })
        assertTrue(store.face.mark.getPixel(0, 0) ushr 24 == 0 && store.face.mark.getPixel(48, 48) ushr 24 == 255)
        shot("69-face") {
            androidx.compose.foundation.layout.Column {
                // As Android shows them: the middle two thirds, cut to a circle.
                for (row in listOf("Claude UI", "«Отступы»", "🚀 Йод", "7 виджетов", "jQuery", "Щётка", "Фото", "Ёлка", "🙂").withIndex().chunked(3)) {
                    androidx.compose.foundation.layout.Row {
                        for ((i, title) in row) {
                            val whole = store.face.avatar("chat$i", title)
                            val edge = whole.width / 6
                            val shown = android.graphics.Bitmap.createBitmap(whole, edge, edge, whole.width - 2 * edge, whole.height - 2 * edge)
                            androidx.compose.foundation.Image(shown.asImageBitmap(), null, androidx.compose.ui.Modifier.padding(8.dp).size(100.dp).clip(androidx.compose.foundation.shape.CircleShape))
                        }
                    }
                }
                androidx.compose.foundation.Image(store.face.mark.asImageBitmap(), null, androidx.compose.ui.Modifier.size(100.dp))
            }
        }
        suggest(s, "Подними влажность")
        assertEquals(listOf("Подними влажность", "Ответить"), now().actions.map { it.title })
        assertTrue(now().flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE != 0)
        now().actions[0].actionIntent.send()
        // Said, and back in the field: there's no Claude here to read it.
        settle { !s.busy && s.draft.text.toString() == "Подними влажность" }
        assertEquals(0, nm.activeNotifications.size)
        s.draft.edit { replace(0, length, "") }
        // A long one is there to be read whole.
        val long = "Сделай, чтобы отступы сохранялись и после смены темы, и проверь на узкой плитке"
        answered(s)
        suggest(s, long)
        assertEquals(listOf("Отправить подсказку", "Ответить"), now().actions.map { it.title })
        println("notified: " + text(now()))
        assertTrue(text(now()), long in text(now()) && text(now()).lines().size <= 6)
        // Too late once something else was said.
        val old = now().actions[0].actionIntent
        s.sendWords("Другое")
        settle { !s.busy && s.draft.text.toString() == "Другое" }
        old.send()
        repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }
        // Sent, it would be back in the field too.
        assertEquals("Другое", s.draft.text.toString())
        s.draft.edit { replace(0, length, "") }
        // Put away by the user, it doesn't come back.
        answered(s)
        nm.cancelAll()
        suggest(s, "Ещё")
        assertEquals(0, nm.activeNotifications.size)
        // Nor is there one while the chat is in front.
        store.shown = true
        answered(s)
        suggest(s, "Ещё раз")
        assertEquals(0, nm.activeNotifications.size)
    }

    private fun sharedIn() {
        store.show(null)
        store.receive(emptyList(), "https://example.com/recipe Плов на четверых", null, this)
        store.shared!!.files += "/root/Downloads/chat/1796299049823-Отчёт.pdf"
        settle { !store.shared!!.loading }
        shot("88-share-to") { App() }
        store.shareTo(store.saved.first { it.id == WORK })
        assertNull(store.shared)
        val s = store.current!!
        assertEquals(WORK, s.id)
        assertEquals(1, s.files.size)
        assertTrue("Плов" in s.draft.text)
        // One picked in Android's own sheet isn't asked about.
        store.receive(emptyList(), "Ещё", WORK, this)
        settle { store.shared == null }
        assertTrue(s === store.current && s.draft.text.endsWith("\nЕщё"))
        store.receive(emptyList(), "Не туда", null, this)
        store.drop()
        assertTrue("Не туда" !in s.draft.text)
        s.files.clear()
        s.draft.edit { replace(0, length, "") }
        store.show(null)
    }

    /** What can be done in a notification, for each thing it can be of. */
    private fun acted() {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()

        fun now() = nm.activeNotifications.single().notification

        fun messages() = android.app.Notification.MessagingStyle.Message.getMessagesFromBundleArray(now().extras.getParcelableArray(android.app.Notification.EXTRA_MESSAGES))

        fun titles() = now().actions.map { it.title.toString() }

        fun words(vararg parts: String) {
            val text = messages().last().text.toString()
            println("acted: " + text.replace("\n", " / ") + " " + titles())
            for (part in parts) assertTrue(text, part in text)
        }

        fun type(text: String) {
            val action = now().actions.last()
            val filled = android.content.Intent()
            android.app.RemoteInput.addResultsToIntent(action.remoteInputs, filled, android.os.Bundle().apply { putCharSequence(action.remoteInputs.single().resultKey, text) })
            action.actionIntent.send(context, 0, filled)
        }
        val many = ChatQuestion("?", listOf("2" to "", "Два" to "", "Три" to ""), true)
        assertEquals(listOf("2", "2, Три", "Два, Три", "5", "и то, и то"), listOf("2", "1 3", "2, 3", "5", "и то, и то").map { many.picked(it) })
        assertEquals(listOf("Два", "Три"), many.labels("Два, Три"))
        assertNull(many.labels("Своё"))
        assertEquals("1 3", many.copy(many = false).picked("1 3"))

        val s = working()
        store.shown = false
        val questions =
            """{"questions":[{"question":"Какой размер?","options":[{"label":"4×2","description":"Шире"},{"label":"2×2","description":"Уже"}]},{"question":"Что показать?","multiSelect":true,"options":[{"label":"Ветер"},{"label":"Дождь"},{"label":"Влажность"}]},{"question":"Цвет?","options":[{"label":"Серый"},{"label":"Синий"},{"label":"Белый"}]}]}"""
        asks(s, "AskUserQuestion", JSONObject(questions))
        val ask = s.asks.single()
        assertEquals(listOf("4×2", "2×2", "Свой ответ"), titles())
        words("Вопрос 1 из 3", "Какой размер?", "1. 4×2 — Шире")
        now().actions[1].actionIntent.send()
        settle { ask.told.size == 1 }
        assertEquals(listOf("Ответить"), titles())
        words("Вопрос 2 из 3", "3. Влажность")
        type("1, 3")
        settle { ask.told.size == 2 }
        assertEquals(listOf("2×2", "Ветер, Влажность"), ask.told.toList())
        assertEquals(listOf("Серый", "Синий", "Белый"), now().actions.single().remoteInputs.single().choices.map { it.toString() })
        // In the chat it goes on from there.
        shot("87-question-told") { App() }
        type("Синий")
        settle { s.asks.isEmpty() && nm.activeNotifications.isEmpty() }

        asks(s, "Bash", JSONObject().put("command", "rm -r ~/.cache/old-widgets").put("description", "Удалить старый кеш"))
        assertEquals(listOf("Отклонить", "Разрешить", "Иначе"), titles())
        words("Ждёт разрешения", "Удалить старый кеш", "rm -r")
        val waits = now().color
        type("Сначала покажи, что там")
        settle { s.asks.isEmpty() && nm.activeNotifications.isEmpty() }
        asks(s, "ExitPlanMode", JSONObject().put("plan", "## Что сделаю\n\n1. Увеличу температуру"))
        assertEquals(listOf("Изменить"), titles())
        words("Предлагает план", "Увеличу температуру")
        s.asks.clear()

        val until = this.now + 3 * 3_600_000L
        s.read(JSONObject("""{"type":"rate_limit_event","rate_limit_info":{"status":"rejected","resetsAt":${until / 1000},"rateLimitType":"five_hour"}}"""))
        s.read(JSONObject("""{"type":"assistant","error":"rate_limit","message":{"content":[{"type":"text","text":"You've hit your session limit · resets 6pm (Asia/Tashkent)"}]}}"""))
        s.read(JSONObject("""{"type":"result","is_error":true,"result":"You've hit your session limit · resets 6pm (Asia/Tashkent)"}"""))
        assertEquals(1, titles().size)
        words("закончился")
        now().actions[0].actionIntent.send()
        settle { store.schedule.goOnOf(WORK) != null }
        assertEquals(listOf("Не продолжать"), titles())
        words("закончился", "Продолжит сам")
        now().actions[0].actionIntent.send()
        settle { store.schedule.goOnOf(WORK) == null }
        assertEquals(1, titles().size)

        val w = working()
        store.shown = false
        w.ended(1, "broken pipe")
        assertEquals(listOf("Продолжить", "Ответить"), titles())
        words("Прервался", "broken pipe")
        assertTrue(now().color != waits)

        val home = File(context.filesDir, "arch/root/claude").apply { mkdirs() }
        File(home, "Отчёт.pdf").writeBytes(ByteArray(10))
        android.graphics.Bitmap.createBitmap(40, 30, android.graphics.Bitmap.Config.ARGB_8888).let { b -> File(home, "График.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }

        fun gives(vararg names: String) {
            stream(s, """{"type":"message_start"}""")
            s.read(JSONObject().put("type", "assistant").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_use").put("id", "f" + names[0]).put("name", "SendUserFile").put("input", JSONObject().put("files", JSONArray(names.map { "/root/claude/$it" })))))))
            s.read(JSONObject().put("type", "user").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_result").put("tool_use_id", "f" + names[0]).put("content", "ok")))))
            s.read(JSONObject().put("type", "result").put("result", "Готово, посмотри."))
        }
        gives("Отчёт.pdf", "нет.pdf")
        settle { titles().size == 3 }
        assertEquals(listOf("Открыть", "Поделиться", "Ответить"), titles())
        words("Готово, посмотри.", "📎 Отчёт.pdf")
        assertEquals("/root/claude/Отчёт.pdf", shadowOf(now().actions[0].actionIntent).savedIntent.getStringExtra("file"))
        assertTrue(shadowOf(now().actions[1].actionIntent).savedIntent.getBooleanExtra("share", false))
        s.items.add(ChatItem.User(-20, "И график", emptyList()))
        gives("График.png")
        settle { messages().size == 2 }
        assertEquals("image/png", messages()[0].dataMimeType)
        assertEquals("Ответить", titles().last())
        // Or only shown in the answer.
        s.items.add(ChatItem.User(-22, "Ещё раз", emptyList()))
        stream(s, """{"type":"message_start"}""")
        s.read(JSONObject().put("type", "result").put("result", "![Кот на луне](/root/claude/График.png)\n\nТеперь это кот."))
        settle { messages().size == 2 }
        assertEquals(listOf("Открыть", "Поделиться", "Ответить"), titles())
        assertEquals("Теперь это кот.", messages().last().text.toString())
        s.items.add(ChatItem.User(-21, "И всё вместе", emptyList()))
        gives("График.png", "Отчёт.pdf")
        settle { "📎" in messages().last().text }
        assertEquals(listOf("Ответить"), titles())
        words("График.png, Отчёт.pdf")
        // A suggestion too long for a button is there whole, however long the answer.
        val long = "Сделай вертикальный вариант по размеру экрана телефона и поставь его на обои"
        s.items.add(ChatItem.User(-23, "Подробнее", emptyList()))
        stream(s, """{"type":"message_start"}""")
        s.read(JSONObject().put("type", "result").put("result", List(12) { "- Пункт номер ${it + 1}, в котором довольно много слов" }.joinToString("\n")))
        store.tellSuggested(WORK, long)
        words("Пункт номер 1", "Подсказка: $long")
        assertTrue(messages().last().text.toString().lines().sumOf { it.length / 30 + 1 } <= 9)
        nm.cancelAll()
        store.shown = true
    }

    /** Notifications from the little app (claude/), with its own code beside the launcher's. */
    private fun named() {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()
        val pm = shadowOf(context.packageManager)
        val name = store.name
        name.bundled = true
        name.look()
        settle { name.state == ChatName.State.Absent }
        shot("70-name-offered") { App() }
        val signature = arrayOf(android.content.pm.Signature("0a"))
        pm.getInternalMutablePackageInfo(context.packageName).signatures = signature
        pm.installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = ChatName.PACKAGE
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = ChatName.PACKAGE }
                signatures = signature
                longVersionCode = 99
            },
        )
        Robolectric.buildContentProvider(dev.omalauncher.claude.Post::class.java).create(ChatName.PACKAGE)
        shadowOf(nm).setNotificationsEnabled(false)
        name.look()
        settle { name.state == ChatName.State.Silent }
        shot("71-name-silent") { App() }
        name.refuse()
        assertTrue(!name.offered && name.unfinished)
        val refusing = opened()
        shot("72-name-settings") { Over { dev.omalauncher.ui.chat.SettingsScreen(store) {} } }
        store.show(null)
        shadowOf(nm).setNotificationsEnabled(true)
        name.look()
        settle { name.state == ChatName.State.On }
        assertTrue(!name.unfinished)

        val s = opened()
        store.shown = false

        fun answered() {
            stream(s, """{"type":"message_start"}""")
            s.read(JSONObject().put("type", "result").put("result", ANSWER))
        }
        answered()
        settle { nm.activeNotifications.size == 1 }
        // The launcher's own have a tag.
        assertEquals(null, nm.activeNotifications.single().tag)
        assertEquals(WORK, nm.activeNotifications.single().notification.shortcutId)
        assertTrue(!nm.activeNotifications.single().notification.allowSystemGeneratedContextualActions)
        assertTrue(nm.activeNotifications.single().notification.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE != 0)
        val shortcut = context.getSystemService(android.content.pm.ShortcutManager::class.java).dynamicShortcuts.single { it.id == WORK }
        assertEquals("dev.omalauncher.claude.Door", shortcut.intent!!.component!!.className)
        s.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", "Ещё"))
        settle { nm.activeNotifications.single().notification.actions.size == 2 }
        // Read, it's gone.
        store.show(s)
        settle { nm.activeNotifications.isEmpty() }
        // Put away by the user, it doesn't come back with a suggestion.
        answered()
        settle { nm.activeNotifications.size == 1 }
        nm.cancelAll()
        s.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", "Снова"))
        repeat(10) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(20)
        }
        assertEquals(0, nm.activeNotifications.size)
        // Not allowed any more, they're the launcher's again.
        nm.getNotificationChannel("chat").importance = android.app.NotificationManager.IMPORTANCE_NONE
        answered()
        settle { nm.activeNotifications.size == 1 }
        assertEquals("chat", nm.activeNotifications.single().tag)
        nm.cancelAll()
        pm.deletePackage(ChatName.PACKAGE)
    }

    private fun ready() {
        val s = opened()

        fun suggest(words: String) = s.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", words))
        assertTrue("--prompt-suggestions" in s.command())
        // Nothing to say to what's only told by the way.
        s.items.add(ChatItem.Reply(-50, "${ChatPlan.QUIET} Проверка прошла."))
        suggest("Выпусти обновление")
        assertNull(s.suggested)
        s.items.removeAt(s.items.lastIndex)
        suggest("Теперь подними влажность")
        shot("64-suggested") { App() }
        // It's in the field as a hint, and its button makes it the user's own words; nothing is sent by that.
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.shows("Теперь подними влажность")
            val talk = screen.y("Сделал: было")
            assertFalse("the hint's own words are gone", screen.has("Сообщение"))
            assertEquals(emptyList<String>(), screen.nameless())
            screen.touch("Поставить подсказку в поле")
            assertEquals("Теперь подними влажность", s.draft.text.toString())
            assertFalse(s.busy)
            assertFalse(screen.has("Поставить подсказку в поле"))
            assertEquals("the talk moved", talk, screen.y("Сделал: было"), 2f)
            screen.picture("64-suggested-taken")
        }
        s.draft.edit { replace(0, length, "") }

        fun behind(vararg tasks: String) = s.read(JSONObject().put("type", "system").put("subtype", "background_tasks_changed").put("tasks", JSONArray(tasks.mapIndexed { i, about -> JSONObject().put("task_id", "t$i").put("description", about) })))
        behind("Жду проверку и картинки с буквами")
        shot("73-background-suggested") { App() }
        behind("Жду проверку и картинки с буквами", "Собираю виджет")
        shot("74-background-two") { App() }
        behind()
        // There again when the chat is opened anew, and not once something else was said in it.
        store.show(null)
        store.forget()
        val again = opened()
        assertTrue(again !== s)
        assertEquals("Теперь подними влажность", again.suggested)
        assertEquals(null, store.suggestedIn(WORK, "another"))
        store.keepReady(null, ChatReady("Проверь на узкой плитке", true))
        store.keepReady(null, ChatReady("Собери сводку по почте и задачам", false))
        store.keepReady(null, ChatReady("Сохрани в Git", true))
        val (git, mail, check) = store.ready
        store.keepReady(mail, null)
        store.keepReady(check, check.copy(send = false), toFront = true)
        assertEquals(listOf("Проверь на узкой плитке", "Сохрани в Git"), store.ready.map { it.text })
        assertEquals(git, store.ready[1])
        assertEquals(store.ready, ChatStore(context, Proot(context, launcherBinds(context))).ready)
        again.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", "Сделай, чтобы отступы сохранялись и после смены темы, и проверь на узкой плитке"))
        shot("67-suggested-long") { App() }
        shot("65-ready-all") { Over { ReadySheet(store, ReadyScreen.All, {}) {} } }
        shot("66-ready-one") { Over { ReadySheet(store, ReadyScreen.One(store.ready[1]), {}) {} } }
        again.draft.edit { append("Другое") }
        again.send()
        assertEquals(null, again.suggested)
        assertEquals(null, store.suggestedIn(WORK, (again.items.last { it is ChatItem.User } as ChatItem.User).after))
        settle { !again.busy }

        // The field's own button sends it as it is, but not what's only seen in part.
        fun hinted(words: String) = again.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", words))
        // There's no Claude here: what was sent is in the field again.
        again.draft.edit { replace(0, length, "") }
        hinted("Проверь отступы на узкой плитке. ".repeat(8).trim())
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            val from = System.currentTimeMillis()
            settle {
                screen.pass(2)
                System.currentTimeMillis() - from > 1200
            }
            assertTrue(screen.has("Поставить подсказку в поле"))
            assertFalse("what isn't seen whole can't be sent", screen.has("Отправить подсказку"))
            hinted("Проверь и на широкой плитке")
            screen.pass(3)
            assertFalse("a touch meant for the button that stops sends it", screen.has("Отправить подсказку"))
            // By the clock on the wall, which the screen's own runs ahead of.
            settle {
                screen.pass(2)
                screen.has("Отправить подсказку")
            }
            screen.shows("Проверь и на широкой плитке")
            screen.picture("64-suggested-sends")
            val sent = again.said
            screen.touch("Отправить подсказку")
            assertEquals(sent + 1, again.said)
            assertEquals(null, again.suggested)
            settle { !again.busy }
            screen.pass()
            assertEquals("Проверь и на широкой плитке", again.draft.text.toString())
        }
        settle { !again.busy }
        store.suggests = false
        assertTrue("--prompt-suggestions" !in again.command())
    }

    /** One chat is compacted elsewhere than the others. */
    private fun window() {
        val key = "CLAUDE_CODE_AUTO_COMPACT_WINDOW"
        store.refresh()
        settle { store.saved.isNotEmpty() }
        val s = filledTo(460_000)
        assertFalse(key in s.command())
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Модель: ")
            screen.pass()
            screen.press("400 тыс.", last = true)
            screen.pass()
            assertEquals(400_000, s.window)
            assertTrue("$key=400000" in s.command())
            assertEquals(100, s.context100)
            screen.shows("Сейчас в чате 460 тыс. токенов")
            screen.picture("305-window")
            Palette.apply(LIGHT)
            screen.pass()
            screen.picture("306-window-light")
            Palette.apply(DARK)
            assertEquals(emptyList<String>(), screen.nameless())
            screen.press("1 млн", last = true)
            screen.pass()
            assertEquals(46, s.context100)
            assertFalse("it has room enough", screen.has("Сейчас в чате 460 тыс. токенов"))
        }
        // It's this chat's alone, and is kept.
        assertEquals(1_000_000, store.windowOf(WORK))
        assertNull(store.windowOf(id(2)))
        store.show(null)
        store.forget()
        val again = opened()
        assertEquals(1_000_000, again.window)
        again.chooseWindow(null)
        assertFalse(key in again.command())
        assertNull(store.windowOf(WORK))
    }

    private fun filesBack() {
        val s = opened()
        val item = s.items.filterIsInstance<ChatItem.User>().last()
        val home = File(context.filesDir, "arch/root/claude").apply { mkdirs() }
        File(home, "notes.md").writeText("x")
        File(home, "old.txt").writeText("x")
        var sent = false
        store.undo.begin(this, item.uuid, false) { sent = true }
        settle { sent }
        File(home, "notes.md").writeText("yy")
        File(home, "old.txt").delete()
        File(home, "report.html").writeText("new")
        store.undo.end(this, false)
        shot("25-files-back") { Over { FilesBack(s, item) {} } }
    }

    private fun diff() {
        assertEquals("  b\n  c\n- d\n+ D\n  e\n  f", LineDiff.of("a\nb\nc\nd\ne\nf\ng\n", "a\nb\nc\nD\ne\nf\ng\n").text)
        assertEquals("+ x\n+ y", LineDiff.of("", "x\ny\n").text)
        assertEquals("- x", LineDiff.of("x", "").text)
        val random = java.util.Random(7)

        fun some() = List(random.nextInt(30)) { "l" + random.nextInt(5) }
        repeat(500) {
            val a = some()
            val b = some()
            val d = LineDiff.of(a.joinToString("\n"), b.joinToString("\n"))
            assertEquals(b.size - a.size, d.added - d.removed)
            // As few as can be: what stays is the longest they share.
            val most = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices) for (j in b.indices) most[i + 1][j + 1] = if (a[i] == b[j]) most[i][j] + 1 else maxOf(most[i][j + 1], most[i + 1][j])
            assertEquals(a.size - most[a.size][b.size], d.removed)
            // Each half of it is in its text, in order.
            for ((mark, text) in listOf('-' to a, '+' to b)) {
                var at = 0
                for (line in d.text.lines().filter { it.isNotEmpty() && it != LineDiff.GAP && (it[0] == mark || it[0] == ' ') }) {
                    while (at < text.size && text[at] != line.drop(2)) at++
                    assertTrue("$line isn't there", at < text.size)
                    at++
                }
            }
        }
    }

    /** What commands did shows as what Claude's own tools do, and one file goes back by itself. */
    private fun givenFiles() {
        fun words(
            tool: String,
            input: String,
        ) = dev.omalauncher.chat.ChatConnector.of(dev.omalauncher.chat.chatAct(tool, JSONObject(input)).what)!!.let { "${it.name} ${it.does} ${it.about}" }
        assertEquals("Telegram Find такси", words("mcp__tg-user__tg_search", """{"query":"такси"}"""))
        assertEquals("Telegram Look Али", words("mcp__tg-user__tg_read_chat", """{"chat":"Али","limit":5}"""))
        assertEquals("Google Drive Find ", words("mcp__claude_ai_Google_Drive__search_files", "{}"))
        assertEquals("Obsidian Edit Чат", words("mcp__claude_ai_Obsidian__mozg_edit", """{"note":"Чат"}"""))
        val tmp = File(context.filesDir, "arch/root/claude").apply { mkdirs() }
        File(tmp, "Отчёт за ноябрь.pdf").writeBytes(ByteArray(240_000))
        chat(id(9), "Отчёт", 1) {
            user("Сделай отчёт за ноябрь", 3)
            tool("g0", "mcp__tg-user__tg_search", JSONObject().put("query", "такси"), 2)
            result("g0", "ok", 2)
            tool("g1", "SendUserFile", JSONObject().put("files", JSONArray(listOf("/root/claude/Отчёт за ноябрь.pdf", "/root/claude/gone.zip"))).put("caption", "Отчёт"), 2)
            result("g1", "1 file delivered", 2)
            say("Готово: такси 1 240 000 сум, еда 2 100 000.", 1)
        }
        store.refresh()
        settle { store.saved.any { it.id == id(9) } }
        store.openSaved(store.saved.first { it.id == id(9) })
        settle { store.current!!.items.size == 3 }
        shot("82-given") { App() }
        store.current!!.items.add(ChatItem.User(-9, "Добавь сюда", listOf("/root/claude/Отчёт за ноябрь.pdf")))
        store.current!!.items.add(ChatItem.Tools(-10, listOf(dev.omalauncher.chat.ChatStep("g2", dev.omalauncher.chat.chatAct("mcp__tg-user__tg_search", JSONObject("""{"query":"такси"}""")), "{}", "ok"))))
        shot("83-connector") { App() }
        val file = File(tmp, "Отчёт за ноябрь.pdf")
        assertEquals(dev.omalauncher.ui.chat.FileKind.Other, dev.omalauncher.ui.chat.fileKind(file, file.name))
        assertEquals(dev.omalauncher.ui.chat.FileKind.Folder, dev.omalauncher.ui.chat.fileKind(tmp, tmp.name))
        assertEquals(dev.omalauncher.ui.chat.FileKind.Gone, dev.omalauncher.ui.chat.fileKind(File(tmp, "нет"), "нет"))
    }

    private fun made() {
        val s = opened()
        val item = s.items.filterIsInstance<ChatItem.User>().last()
        val home = File(context.filesDir, "arch/root/claude").apply { mkdirs() }
        val notes = File(home, "notes.md")
        notes.writeText("# Погода\n\nТемпература 28\nВлажность 12\n\nПлитка 4×2\n")
        File(home, "old.txt").writeText("x\n")
        File(home, "photo.bin").writeBytes(byteArrayOf(1, 0, 2))
        var sent = false
        store.undo.begin(this, item.uuid, false) { sent = true }
        settle { sent }
        s.lookAtMade(item.uuid)
        notes.writeText("# Погода\n\nТемпература 36, полужирная\nВлажность 12\n\nПлитка 4×2\nПроверено на узкой\n")
        File(home, "old.txt").delete()
        File(home, "new").mkdirs()
        File(home, "new/report.html").writeText("<h1>Готово</h1>\n")
        File(home, "photo.bin").writeBytes(byteArrayOf(1, 0, 3))
        File(home, "gone.tmp").writeText("x")
        File(home, "gone.tmp").delete()
        store.undo.end(this, false)
        s.lookAtMade(item.uuid)
        settle { s.made[item.uuid] != null }

        fun said(c: FileChange) = c.path.removePrefix("/root/claude/") + " " + c.what + " +" + c.added + " -" + c.removed
        assertEquals(setOf("notes.md Changed +2 -1", "old.txt Deleted +0 -1", "new/report.html Created +1 -0", "photo.bin Changed +0 -0"), s.made[item.uuid]!!.mapTo(HashSet(), ::said))
        shot("34-made") { App() }
        // All of the chat: with what its own tools did before files were kept.
        var all: List<FileChange>? = null
        s.allMade { list, _, whole -> if (whole) all = list }
        settle { all != null }
        assertEquals(5, all!!.size)
        assertTrue(all!!.any { it.path.endsWith("weather.owl") && it.added == 1 })
        shot("35-made-list") { Over { Changes(store, s, item.uuid) {} } }
        LiveScreen(context, out).use { screen ->
            screen.show { Over { Changes(store, s, item.uuid) {} } }
            screen.press("notes.md")
            screen.shows("Проверено на узкой")
            screen.picture("36-made-one")
            screen.press("Действия с файлом")
            screen.shows("Вернуть как было")
        }
        var token: String? = null
        s.fileBack(setOf(item.uuid), "/root/claude/notes.md") { token = it }
        settle { token != null }
        assertTrue("Температура 28" in notes.readText())
        assertTrue("another went too", !File(home, "old.txt").exists() && File(home, "new/report.html").exists())
        s.undoBack(token!!)
        settle { "Температура 36" in notes.readText() }
        var gone: String? = null
        s.fileBack(setOf(item.uuid), "/root/claude/new/report.html") { gone = it }
        settle { gone != null }
        assertTrue("its folder stayed", !File(home, "new").exists())
        assertTrue(notes.exists() && !File(home, "old.txt").exists())

        // Of a long chat its end is told of at once, and then all of it.
        val long =
            openedAs("Долгая работа") {
                for (n in 1..40) {
                    user("Вопрос $n", 100 - n)
                    tool("e$n", "Edit", JSONObject().put("file_path", "/root/claude/part$n.kt").put("old_string", "было $n").put("new_string", "стало $n"), 100 - n)
                    result("e$n", "ok", 100 - n)
                    say("Ответ $n", 100 - n)
                }
            }
        val told = ArrayList<Pair<Int, Boolean>>()
        long.allMade { list, _, whole -> told += list.size to whole }
        settle { told.size == 2 }
        println("made: $told")
        assertEquals(listOf(false, true), told.map { it.second })
        assertEquals(40, told[1].first)
        assertTrue("${told[0]}", told[0].first in 1..39)
        LiveScreen(context, out).use { screen ->
            screen.show { Over { Changes(store, long, null) {} } }
            settle { screen.pass(2); screen.has("40 файлов") && !screen.has("смотрю, что было раньше") }
            screen.picture("183-changes-all")
        }
    }

    /** In a long chat, in folded work and in words with markdown among them. */
    private fun found() {
        chat(id(9), "Поиск в чате", 1) {
            for (n in 1..40) {
                user(if (n == 3) "Где лежит синий чайник?" else "Вопрос $n", 100 - n)
                if (n == 20) {
                    say("Сначала посмотрю, что за **синий** чайник.", 100 - n)
                    tool("f$n", "Bash", JSONObject().put("command", "ls").put("description", "Посмотреть"), 100 - n)
                    result("f$n", "ok", 100 - n)
                }
                say(if (n == 12) (1..40).joinToString("\n\n") { if (it == 25) "Вот он, **Синий** чайник, на второй полке." else "Полка номер $it, на ней стоят разные чашки и блюдца." } else "Ответ $n", 100 - n)
            }
        }
        store.refresh()
        settle { store.saved.size == 6 }
        val chat = store.saved.first { it.id == id(9) }
        store.openSaved(chat, "синий чайник")
        val s = store.current!!
        var whole = false
        s.loadAll { whole = true }
        settle { whole }
        assertEquals(40, s.items.filterIsInstance<ChatItem.User>().size)
        val places = find(s.items.toList(), "синий чайник")
        assertEquals(listOf(20, 12, 3), places.map { at -> s.items.take(s.items.indexOfFirst { it.key == at.key } + 1).count { it is ChatItem.User } })
        assertEquals(24, places[1].block)
        shot("37-found", long = true) { App() }
        // By what's in a long answer, and by what's nowhere.
        store.openSaved(chat, "на второй полке")
        settle { store.current!!.items.isNotEmpty() }
        shot("38-found-long", long = true) { App() }
        store.openSaved(chat, "такого нет")
        settle { store.current!!.items.isNotEmpty() }
        shot("39-found-none", long = true) { App() }
        assertNull(store.current!!.find)
    }

    /** As big as the owner's biggest, three quarters of it pictures. The numbers are for comparing, a phone is slower. */
    private fun speed() {
        val picture = "A".repeat(700_000)
        val output = "строка вывода команды, каких много\n".repeat(60)
        chat(id(9), "Огромный чат", 1) {
            for (n in 1..900) {
                user("Вопрос $n", 1000 - n)
                for (k in 1..6) {
                    tool("h$n-$k", "Edit", JSONObject().put("file_path", "/root/f$k.kt").put("old_string", "было $n").put("new_string", "стало $n"), 1000 - n)
                    if (k == 1 && n % 14 == 0) picture("h$n-$k", picture, 1000 - n) else result("h$n-$k", output, 1000 - n)
                }
                say("Ответ $n: " + "довольно длинный рассказ о том, что сделано. ".repeat(12), 1000 - n)
            }
        }
        store.refresh()
        settle { store.saved.size == 6 }
        val chat = store.saved.first { it.id == id(9) }

        fun <T> timed(
            what: String,
            work: () -> T,
        ): T {
            val began = System.nanoTime()
            return work().also { println("speed: $what ${(System.nanoTime() - began) / 1_000_000} ms") }
        }
        println("speed: " + (chat.file.length() shr 20) + " MB")
        timed("first page") { ChatThread.page(chat.file, "") }
        timed("first page again") { ChatThread.page(chat.file, "") }
        val all = timed("all of it") { ChatThread.page(chat.file, "", upTo = 0) }.items
        timed("search") {
            store.search("рассказ О ТОМ")
            settle { !store.searching }
        }
        assertEquals(setOf(id(9)), store.hits.keys)
        val rows = TurnRows()
        val first = timed("rows") { rows.of(all, true) }
        timed("rows, 100 more times") { repeat(100) { rows.of(all.toList(), true) } }
        assertEquals(first, TurnRows().of(all, true))
        assertEquals(first.size, rows.of(all, true).size)
        timed("changes of all") { assertEquals(6, changes(all).size) }
    }

    private fun openedAs(
        title: String,
        write: Lines.() -> Unit,
    ): ChatSession {
        chat(id(9), title, 1, write)
        store.refresh()
        settle { store.saved.size == 6 }
        store.openSaved(store.saved.first { it.id == id(9) })
        return store.current!!.also { s -> settle { !s.loading && s.items.isNotEmpty() } }
    }

    /** For all chats: each choice does what it says, and what's under them is as it was. */
    private fun settings() {
        val claude = File(context.filesDir, "arch/root/.claude")
        val file = File(claude, "settings.json")
        file.writeText("{\n  \"theme\": \"dark\",\n  \"hooks\": {\"Stop\": [{\"command\": \"~/a/b \\\"c\\\"\"}]}\n}\n")
        File(context.filesDir, "arch/root/.claude.json").writeText("""{"oauthAccount":{"emailAddress":"name@example.com"}}""")
        File(context.filesDir, "arch/root/shop").mkdirs()
        store.refresh()
        settle { store.saved.isNotEmpty() }
        val before = store.openNew()
        assertEquals(dev.omalauncher.chat.ChatMode.Ask, before.mode)
        // Without words in it it isn't kept.
        before.draft.edit { append("Начатое") }
        store.show(null)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("172-list-gear")
            screen.press("Меню")
            screen.press("Настройки")
            screen.picture("173-settings")
            screen.press("Новые чаты")
            screen.shows("Спрашивает, как выбрано последним")
            screen.press("Разрешения")
            screen.shows("Что выбрано в одном чате")
            screen.picture("174-settings-mode")
            screen.press("Решает сам")
            screen.back()
            assertEquals(dev.omalauncher.chat.ChatMode.Auto, store.newMode)
            assertEquals("the one that's opened and not begun, too", dev.omalauncher.chat.ChatMode.Auto, before.mode)
            screen.press("Модель")
            screen.press("Sonnet 5.5")
            assertEquals("sonnet", before.model)
            screen.press("По умолчанию")
            screen.press("Высокая")
            screen.picture("175-settings-model")
            screen.back()
            screen.shows("Opus 5.5, глубина: высокая")
            assertEquals(listOf(null, "high"), listOf(before.model, before.effort))
            assertEquals("a chat that's there keeps its own", dev.omalauncher.chat.ChatMode.Ask, store.optionsOf(WORK).mode)
            screen.picture("176-settings-new")
            screen.back()
            screen.press("Размер текста, мысли, команды")
            screen.picture("177-settings-look")
            screen.press("Переносить строки команд")
            screen.picture("177-settings-look-wrapped")
            screen.back()
            screen.press("Что ответить, готовые просьбы")
            screen.press("10 с")
            assertEquals(listOf(true, 10), listOf(store.wraps, store.pause))
            screen.picture("178-settings-writing")
            screen.press("Готовые просьбы")
            screen.press("Новая просьба")
            screen.back()
            screen.shows("Новая просьба")
            screen.back()
            screen.shows("Пауза в диктовке")
            screen.back()
            screen.press("О чём сообщать")
            screen.press("Об ответах")
            assertFalse(store.tellsAnswers)
            screen.picture("178-settings-notices")
            screen.back()
            screen.press("Обрывы сети, общие правила")
            settle { screen.pass(2); screen.has("name@example.com") }
            screen.picture("178-settings-claude")
            screen.back()
            screen.press("Сколько хранить чаты")
            settle { screen.pass(2); screen.has("30 дней") && !screen.has("…") }
            screen.press("Год")
            settle { store.claudeHas.days() == 365 }
            assertEquals("{\n  \"theme\": \"dark\",\n  \"hooks\": {\n    \"Stop\": [\n      {\n        \"command\": \"~/a/b \\\"c\\\"\"\n      }\n    ]\n  },\n  \"cleanupPeriodDays\": 365\n}\n", file.readText())
            // One that isn't to be understood stays as it is.
            file.writeText("{ broken")
            assertFalse(store.claudeHas.days(30))
            assertEquals("{ broken", file.readText())
            screen.picture("178-settings-kept")
            assertEquals(emptyList<String>(), screen.nameless())
            screen.back()
            Palette.apply(LIGHT)
            screen.pass()
            screen.picture("179-settings-light")
            Palette.apply(DARK)
            screen.back()
            assertFalse("back at the list", screen.has("Что ответить, готовые просьбы"))
            // From a chat, which is there after it.
            store.openSaved(store.saved.first { it.id == WORK })
            screen.pass()
            screen.press("Действия с чатом")
            screen.press("Переименовать")
            screen.back()
            assertFalse("nothing is left of the menu", screen.has("Закрепить") || screen.has("Открепить"))
            screen.press("Действия с чатом")
            assertEquals(emptyList<String>(), screen.nameless())
            assertFalse("what holds for all chats isn't there", screen.has("Настройки") || screen.has("Готовые просьбы"))
            screen.back()
            assertEquals(WORK, store.current?.id)
            // What this chat holds is one thing, and the plan's limits another.
            screen.press("Отступы в виджете погоды")
            screen.press("Контекст")
            screen.shows("Сжать контекст")
            screen.picture("182-context")
            screen.back()
        }
        // Of an answer there's no word, and of a question there is.
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()
        val s = store.current!!
        settle { !s.loading }
        store.shown = false
        stream(s, """{"type":"message_start"}""")
        s.read(JSONObject().put("type", "result").put("result", ANSWER))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, nm.activeNotifications.size)
        assertTrue("it's marked in the list", WORK in store.unread)
        asks(s, "Bash", JSONObject().put("command", "ls"))
        settle { nm.activeNotifications.isNotEmpty() }
        store.shown = true
    }

    /** Which chats took most, when Claude compacts them, and that another thing is cheaper in a new one. */
    private fun spent() {
        val claude = File(context.filesDir, "arch/root/.claude")
        val projects = File(claude, "projects")

        fun answer(
            id: String,
            written: Int,
            agoMs: Long = 0,
            model: String = "claude-opus-5-5",
        ) = JSONObject()
            .put("type", "assistant")
            .put("uuid", "spent-$id")
            .put("timestamp", java.time.Instant.ofEpochMilli(System.currentTimeMillis() - agoMs).toString())
            .put("message", JSONObject().put("id", id).put("model", model).put("role", "assistant").put("content", JSONArray()).put("usage", JSONObject().put("input_tokens", 0).put("cache_read_input_tokens", 0).put("cache_creation_input_tokens", written).put("output_tokens", 0)))
            .toString() + "\n"

        val usage = JSONObject("""{"input_tokens":1000000,"cache_read_input_tokens":1000000,"cache_creation_input_tokens":2000000,"cache_creation":{"ephemeral_5m_input_tokens":1000000},"output_tokens":1000000}""")
        assertEquals(4 + 0.2 + 5 + 8 + 20, dev.omalauncher.chat.ChatSpent.cost("claude-opus-5-5", usage), 1e-9)
        assertEquals(0.0, dev.omalauncher.chat.ChatSpent.cost("<synthetic>", usage), 0.0)
        val dir = File(context.filesDir, "spent").apply { deleteRecursively() }
        val one = File(dir, "p/one.jsonl").apply { parentFile!!.mkdirs() }
        val agent = File(dir, "p/one/subagents/agent-1.jsonl").apply { parentFile!!.mkdirs() }
        val two = File(dir, "p/two.jsonl")
        val kept = File(dir, "kept")
        val day = 24 * 3600_000L

        fun costs(
            spent: dev.omalauncher.chat.ChatSpent,
            ago: Long = 7 * day,
        ) = spent.since(System.currentTimeMillis() - ago).single().associate { (chat, cost) -> chat to (cost * 1000).toInt() }
        // Each part of an answer says what it all took; what's long is no answer, and a line may be half written.
        one.writeText(answer("a", 1_000) + answer("a", 125_000) + "x".repeat(5 shl 20) + "\n" + answer("b", 125_000, 3 * day) + answer("old", 125_000, 9 * day) + answer("c", 250_000).take(60))
        one.setLastModified(System.currentTimeMillis() - 5_000)
        agent.writeText(answer("d", 125_000))
        agent.setLastModified(System.currentTimeMillis() - 4_000)
        two.writeText(answer("a", 125_000) + answer("e", 125_000))
        val spent = dev.omalauncher.chat.ChatSpent(dir, kept)
        assertEquals(mapOf("one" to 3000, "two" to 1000), costs(spent))
        assertEquals(mapOf("one" to 2000, "two" to 1000), costs(spent, day))
        one.appendText(answer("c", 250_000).drop(60))
        one.setLastModified(System.currentTimeMillis() - 5_000)
        assertEquals("the rest of it, by what was kept", mapOf("one" to 5000, "two" to 1000), costs(dev.omalauncher.chat.ChatSpent(dir, kept)))
        one.writeText(answer("f", 125_000) + " ".repeat(6 shl 20) + "\n")
        one.setLastModified(System.currentTimeMillis() - 5_000)
        assertEquals("written anew", mapOf("one" to 2000, "two" to 2000), costs(dev.omalauncher.chat.ChatSpent(dir, kept)))
        kept.writeText("another")
        assertEquals(mapOf("one" to 2000, "two" to 2000), costs(dev.omalauncher.chat.ChatSpent(dir, kept)))

        File(projects, "-root-claude/$WORK.jsonl").appendText(answer("w", 520_000))
        File(projects, "-root-claude/${id(2)}.jsonl").appendText(answer("l", 270_000, 2 * day))
        File(projects, "-root/${id(3)}.jsonl").appendText(answer("r", 130_000, 2 * day))
        File(projects, "-root-claude/${id(4)}.jsonl").appendText(answer("n", 60_000, 3 * day))
        File(projects, "-root-claude/gone/subagents").apply { mkdirs() }.resolve("agent-2.jsonl").writeText(answer("g", 20_000, day * 2))
        val file = File(claude, "settings.json")
        file.writeText("""{"theme":"dark","modelSettings":{"claude-opus-5-5":{"autoCompactWindow":200000},"claude-sonnet-5-5":{"effortLevel":"high","autoCompactWindow":"auto"}}}""")
        assertEquals(200_000, store.claudeHas.window())
        store.refresh()
        settle { store.saved.isNotEmpty() }
        store.learnRoom("claude-opus-5-5", 400_000, ChatWho.Claude)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Меню")
            screen.press("Настройки")
            screen.press("Что съедает лимит")
            settle { screen.pass(2); screen.has("52%") && screen.has("Около 200 тыс. токенов") }
            screen.shows("27%")
            screen.shows("13%")
            screen.shows("Остальные")
            screen.picture("211-spent")
            screen.press("Раньше")
            settle { store.claudeHas.window() == 250_000 && store.roomOf("claude-opus-5-5") == 0 }
            assertEquals("""{"theme":"dark","modelSettings":{"claude-sonnet-5-5":{"effortLevel":"high"}},"autoCompactWindow":250000}""", JSONObject(file.readText()).toString())
            screen.pass()
            assertFalse(screen.has("Около 200 тыс. токенов"))
            screen.press("Обычно")
            settle { store.claudeHas.window() == null }
            assertFalse("autoCompactWindow" in file.readText())
            screen.press("Сегодня")
            screen.shows("100%")
            assertFalse(screen.has("27%"))
            Palette.apply(LIGHT)
            screen.pass()
            screen.picture("212-spent-today")
            Palette.apply(DARK)
            assertEquals(emptyList<String>(), screen.nameless())
            screen.press("100%")
            assertEquals(WORK, store.current?.id)
            screen.pass()
            assertFalse("the settings are closed", screen.has("Какие чаты тратят больше"))
        }

        // A long chat nobody wrote in for hours.
        chat(id(9), "Большая переделка", 120) {
            user("Переделай главный экран", 180)
            say("Переделал, посмотри.", 120)
        }
        File(projects, "-root-claude/${id(9)}.jsonl").appendText(JSONObject(answer("big", 0, 120 * 60_000L)).apply { getJSONObject("message").put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "И на телефоне тоже."))).getJSONObject("usage").put("cache_read_input_tokens", 180_000) }.toString() + "\n")
        store.learnRoom("claude-opus-5-5", 400_000, ChatWho.Claude)
        store.show(null)
        store.refresh()
        settle { store.saved.any { it.id == id(9) } }
        store.openSaved(store.saved.first { it.id == id(9) })
        val s = store.current!!
        settle { !s.loading && s.contextTokens == 180_000 }
        LiveScreen(context, out).use { screen ->
            screen.show(keyboard = 300) { App() }
            val offer = "Для нового дела выгоднее новый чат"
            assertFalse("nothing is written", screen.has(offer))
            s.draft.edit { append("Сделай виджет с курсом валют") }
            screen.pass()
            screen.shows(offer)
            screen.picture("213-another")
            assertEquals(emptyList<String>(), screen.nameless())
            s.quote = ChatQuote.of("Переделал", own = false, part = true)
            screen.pass()
            assertFalse("it's an answer", screen.has(offer))
            s.quote = null
            screen.pass()
            s.files += "/root/a.txt"
            screen.press("Перенести")
            val new = store.current!!
            assertNull(new.id)
            assertEquals(listOf("Сделай виджет с курсом валют", listOf("/root/a.txt"), s.cwd), listOf(new.draft.text.toString(), new.files.toList(), new.cwd))
            assertEquals("", s.draft.text.toString())
            assertTrue(s.files.isEmpty())
            screen.pass()
            assertFalse(screen.has(offer))
            screen.picture("214-another-new")
            store.openSaved(store.saved.first { it.id == id(9) })
            val again = store.current!!
            settle { !again.loading && again.contextTokens == 180_000 }
            again.draft.edit { append("Ещё одно") }
            screen.pass()
            screen.press("Не предлагать в этом чате")
            screen.pass()
            assertFalse(screen.has(offer))
            assertTrue("for good", id(9) in ChatStore(context, Proot(context, launcherBinds(context))).stayed)
        }
    }

    /** What's read stays where it is while more is written and cards open, and at the end the newest is in sight. */
    private fun reading() {
        val s = opened()
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"$WORK","permissionMode":"auto"}"""))
        stream(s, """{"type":"message_start"}""")
        stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")

        fun say(text: String) = stream(s, JSONObject().put("type", "content_block_delta").put("delta", JSONObject().put("type", "text_delta").put("text", text)).toString())

        fun part(n: Int) = "Часть $n: виджет берёт погоду раз в час и хранит последнюю, поэтому без интернета на экране остаётся прежняя, а не пустая плитка.\n\n"
        for (n in 1..14) say(part(n))
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.shows("Часть 14")
            // A step, then words again: each comes under the last row.
            s.read(JSONObject("""{"type":"assistant","message":{"content":[{"type":"tool_use","id":"r1","name":"Bash","input":{"command":"owl-check weather.owl","description":"Проверить виджет"}}]}}"""))
            screen.pass()
            screen.shows("Проверить виджет")
            s.read(JSONObject("""{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"r1","content":"weather.owl: compiles"}]}}"""))
            stream(s, """{"type":"message_start"}""")
            stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
            for (n in 21..34) say(part(n))
            screen.pass()
            screen.shows("Часть 34")
            screen.scroll(900f)
            val at = screen.y("Часть 30")
            for (n in 35..38) {
                say(part(n))
                screen.pass(6)
            }
            assertEquals("what's read stays", at, screen.y("Часть 30"), 2f)
            assertFalse(screen.sees("Часть 38"))
            screen.picture("120-reading-on")
            s.read(JSONObject().put("type", "result").put("result", "Готово"))
            screen.pass()
            assertEquals("when it's done, too", at, screen.y("Часть 30"), 2f)
            screen.press("К последнему")
            screen.shows("Часть 38")
            // And follows again.
            s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"$WORK","permissionMode":"auto"}"""))
            stream(s, """{"type":"message_start"}""")
            stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
            for (n in 41..44) {
                say(part(n))
                screen.pass(6)
            }
            screen.shows("Часть 44")
        }
        // Folded work opens in a sheet over the talk, which stays as it was.
        store.current = null
        openedAs("Свёрнутая работа") {
            for (n in 1..5) {
                user("Вопрос $n", 40 - n)
                say("Ответ $n: " + "что сделано и почему именно так. ".repeat(9), 40 - n)
            }
            user("Проверь виджеты", 18)
            for (n in 1..6) {
                tool("f$n", "Bash", JSONObject().put("command", "owl-check $n.owl").put("description", "Проверить виджет $n"), 17)
                result("f$n", "ok", 16)
                say("Виджет $n в порядке.", 15)
            }
            say("Все шесть в порядке.", 2)
        }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("6 действий")
            screen.shows("Проверить виджет 1")
            screen.picture("121-work-sheet")
            screen.press("Проверить виджет 3")
            screen.shows("owl-check 3.owl")
            screen.picture("129-opened-at-bottom")
            assertFalse("a short line has nothing to wrap", screen.sees("Не переносить"))
            screen.back()
            assertFalse(screen.has("owl-check 3.owl"))
            screen.press("Закрыть")
            assertFalse("the sheet is gone", screen.has("Проверить виджет 1"))
            screen.shows("Все шесть в порядке")
        }
        store.current = null
        chats()
        openedShort()
    }

    private fun openedShort() {
        openedAs("Короткий") {
            user("Проверь виджет", 18)
            tool("d1", "Bash", JSONObject().put("command", "owl-check").put("description", "Проверить виджет"), 17)
            result("d1", "ok", 16)
            say("Виджет в порядке.", 2)
        }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("1 действие")
            screen.shows("Проверить виджет")
            assertFalse("all of it is in sight", screen.sees("К последнему"))
        }
    }

    private fun plain(text: String) = dev.omalauncher.ui.chat.styled(text, androidx.compose.ui.graphics.Color.Red, androidx.compose.ui.graphics.Color.Red) {}.text

    private fun files(text: String): List<String> {
        val to = ArrayList<String>()
        val shown = dev.omalauncher.ui.chat.styled(text, androidx.compose.ui.graphics.Color.Red, androidx.compose.ui.graphics.Color.Red) { to += it }
        shown.getLinkAnnotations(0, shown.length).forEach { (it.item as? androidx.compose.ui.text.LinkAnnotation.Clickable)?.let { l -> l.linkInteractionListener?.onClick(l) } ?: to.add((it.item as androidx.compose.ui.text.LinkAnnotation.Url).url) }
        return to
    }

    private fun markdown() {
        // Lists: how deep, and what goes on under an item.
        val list = dev.omalauncher.ui.chat.blocks("1. Первое\n   - внутри\n      - глубже\n\n   Ещё о первом\n\n   ```sh\n   ls\n     -la\n   ```\n2. Второе\n\nКонец")
        assertEquals(listOf(0, 1, 2, 0), list.filterIsInstance<dev.omalauncher.ui.chat.Block.Item>().map { it.depth })
        assertEquals(listOf("Ещё о первом" to "1.", "Конец" to null), list.filterIsInstance<dev.omalauncher.ui.chat.Block.Paragraph>().map { it.text to it.of?.mark })
        assertEquals(listOf("ls\n  -la" to "1."), list.filterIsInstance<dev.omalauncher.ui.chat.Block.Code>().map { it.text to it.of?.mark })
        // Code in a line isn't the beginning of a block, and a heading keeps its last sign.
        assertEquals(2, dev.omalauncher.ui.chat.blocks("```ls -la```\n\nДальше").size)
        assertEquals("Про C#", (dev.omalauncher.ui.chat.blocks("## Про C#").single() as dev.omalauncher.ui.chat.Block.Heading).text)
        // Pictures among words, and files with spaces and brackets in their names.
        assertEquals(
            listOf("/sdcard/Download/фото (1).png", "/root/a b.png"),
            dev.omalauncher.ui.chat.blocks("Вот: ![до](/sdcard/Download/фото (1).png) и ![после](<~/a b.png>)").filterIsInstance<dev.omalauncher.ui.chat.Block.Picture>().map { it.path },
        )
        assertEquals(listOf("/sdcard/Download/фото (1).png"), dev.omalauncher.chat.picturesIn("![до](/sdcard/Download/фото (1).png)"))
        assertEquals(listOf("/sdcard/Download/Отчёт за ноябрь (2).pdf"), files("[отчёт](/sdcard/Download/Отчёт за ноябрь (2).pdf)"))
        assertEquals(listOf("/root/a.kt", "src/b.kt", "https://a.uz/x_(y)", "http://localhost:80/"), files("`~/a.kt:12-20`, [b](src/b.kt:3), https://a.uz/x_(y). `http://localhost:80/`"))
        assertEquals("1 * 2, _так_, жирно, курсив, __init__, 2 ** 3 ** 4", plain("1 \\* 2, \\_так\\_, __жирно__, *курсив*, __init__, 2 ** 3 ** 4"))
        assertEquals(listOf(-1, 0, 1), (dev.omalauncher.ui.chat.blocks("|а|б|в|\n|-|:-:|-:|\n|1|2|3|").single() as dev.omalauncher.ui.chat.Block.Table).sides)

        // While it's written: as it will be.
        for ((half, whole) in listOf(
            "Это **важ" to "Это **важ**",
            "Это **важно*" to "Это **важно**",
            "Это **" to "Это ",
            "Набери `ls -l" to "Набери `ls -l`",
            "Смотри [сюда](https://a.u" to "Смотри сюда",
            "Смотри [сю" to "Смотри сю",
            "Есть\n-" to "Есть",
            "Есть\n\n| а | б |\n|--" to "Есть\n",
            "Есть\n\n| а | б |\n" to "Есть\n",
            "| а | б |\n|---|---|\n| 1" to "| а | б |\n|---|---|\n| 1",
            "```sh\nls **\n``" to "```sh\nls **",
            "Готово, a[0] и **всё**." to "Готово, a[0] и **всё**.",
        )) {
            assertEquals(whole, dev.omalauncher.ui.chat.settled(half))
        }
        assertEquals(ANSWER, dev.omalauncher.ui.chat.settled(ANSWER))
        for (n in 1..ANSWER.length) {
            val drawn = dev.omalauncher.ui.chat.blocks(dev.omalauncher.ui.chat.settled(ANSWER.take(n))).filter { it is dev.omalauncher.ui.chat.Block.Paragraph || it is dev.omalauncher.ui.chat.Block.Item }
            for (block in drawn) {
                val words = plain(if (block is dev.omalauncher.ui.chat.Block.Item) block.text else (block as dev.omalauncher.ui.chat.Block.Paragraph).text)
                assertFalse("$n: $words", "**" in words || '`' in words || '|' in words)
            }
        }

        // Columns: with room as wide as their words ask for, then sharing it, then wider than the screen.
        assertEquals(listOf(100, 300), dev.omalauncher.ui.chat.columnWidths(400, listOf(50, 150), listOf(50, 80), 80, 200))
        assertEquals(400, dev.omalauncher.ui.chat.columnWidths(400, listOf(60, 900), listOf(50, 80), 80, 200).sum())
        assertEquals(60, dev.omalauncher.ui.chat.columnWidths(400, listOf(60, 900), listOf(50, 80), 80, 200)[0])
        assertEquals(listOf(200, 200, 200, 200), dev.omalauncher.ui.chat.columnWidths(400, listOf(900, 900, 900, 900), listOf(80, 80, 80, 80), 120, 200))

        openedAs("Что делать дальше") {
            user("Собери, что осталось", 4)
            say(LISTS, 3)
        }
        shot("122-markdown") { App() }
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        shot("123-markdown-big") { App() }
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
        store.current = null
        chats()
        Palette.apply(LIGHT)
        openedAs("Сравнение") {
            user("Сравни варианты", 4)
            say(TABLES, 3)
        }
        shot("124-tables-light") { App() }
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        shot("125-tables-big") { App() }
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
    }

    /** What's done is a line among the words, with the pictures looked at; the latest says for how long it goes on. */
    private fun workLines() {
        val home = File(context.filesDir, "arch/root/claude")
        drawnPicture(File(home, "svetlaya.png"), 540, 1200, 0xFFB5651D)
        drawnPicture(File(home, "temnaya.png"), 540, 1200, 0xFF356859)
        val s = opened()
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"$WORK","permissionMode":"auto"}"""))

        fun say(text: String) {
            stream(s, """{"type":"message_start"}""")
            stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
            s.read(JSONObject().put("type", "stream_event").put("event", JSONObject().put("type", "content_block_delta").put("delta", JSONObject().put("type", "text_delta").put("text", text))))
        }

        fun does(
            id: String,
            tool: String,
            vararg input: Pair<String, String>,
            done: Boolean = true,
        ) {
            s.read(JSONObject().put("type", "assistant").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_use").put("id", id).put("name", tool).put("input", JSONObject(input.toMap()))))))
            if (done) s.read(JSONObject().put("type", "user").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_result").put("tool_use_id", id).put("content", "ok")))))
        }
        say("Проверяю, как виджет выглядит в обеих темах.")
        does("w1", "Bash", "command" to "owl-check weather.owl", "description" to "Нарисовать виджет в светлой теме")
        does("w2", "Bash", "command" to "owl-check weather.owl --dark", "description" to "Нарисовать виджет в тёмной теме")
        does("w3", "Read", "file_path" to "/root/claude/svetlaya.png")
        does("w4", "Read", "file_path" to "/root/claude/temnaya.png")
        say("В тёмной теме подпись бледная. Делаю её ярче и заодно выравниваю температуру по верху.")
        does("w5", "Read", "file_path" to "/root/claude/weather.owl")
        does("w6", "Edit", "file_path" to "/root/claude/weather.owl", "old_string" to "color: muted", "new_string" to "color: foreground")
        does("w7", "Grep", "pattern" to "muted")
        does("w8", "mcp__claude_ai_Notion__search", "query" to "погода")
        say("Теперь проверю ещё раз.")
        does("w9", "Bash", "command" to "owl-check weather.owl", "description" to "Проверить обе темы и крупный шрифт", done = false)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.shows("Выполнено 2 команды, прочитано 2 файла")
            screen.shows("Изменён weather.owl, 1 поиск по файлам, Notion")
            screen.picture("241-work-lines")
            screen.press("Выполнено 2 команды")
            screen.shows("Прочитан temnaya.png")
            screen.picture("242-work-lines-open")
        }
        Palette.apply(LIGHT)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Изменён weather.owl")
            screen.picture("243-work-lines-light")
        }
        Palette.apply(DARK)
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("244-work-lines-big")
            screen.press("Изменён weather.owl")
            screen.picture("245-work-lines-big-open")
        }
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
    }

    /** Claude's plan over its work, as the Claude app draws it, kept as the app's later calls move it on. */
    /** The launcher updates itself only when the phone is free: put away a while, online, charged enough, no call, Claude done. */
    private fun autoUpdate() {
        var claude = false
        val updates = dev.omalauncher.LauncherUpdates(context) { claude }
        assertTrue("on unless the user turns it off", updates.auto)
        val power = shadowOf(context.getSystemService(android.os.PowerManager::class.java))
        power.setIsInteractive(true)
        assertEquals("in use", updates.busyWith())
        power.setIsInteractive(false)
        updates.offSince = System.currentTimeMillis()
        assertEquals("just put away", updates.busyWith())
        updates.offSince = System.currentTimeMillis() - 4 * 60_000L
        val net = context.getSystemService(android.net.ConnectivityManager::class.java)
        val offline = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        shadowOf(offline).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(net).setNetworkCapabilities(net.activeNetwork, offline)
        assertEquals("offline", updates.busyWith())
        // Mobile data is as good as Wi-Fi.
        val online = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        shadowOf(online).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(online).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(online).addTransportType(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
        shadowOf(net).setNetworkCapabilities(net.activeNetwork, online)
        val battery = shadowOf(context.getSystemService(android.os.BatteryManager::class.java))
        battery.setIsCharging(false)
        battery.setIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY, 12)
        assertEquals("battery", updates.busyWith())
        battery.setIsCharging(true)
        assertNotEquals("battery", updates.busyWith())
        battery.setIsCharging(false)
        battery.setIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY, 80)
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        audio.mode = android.media.AudioManager.MODE_IN_CALL
        assertEquals("call", updates.busyWith())
        audio.mode = android.media.AudioManager.MODE_NORMAL
        claude = true
        assertEquals("working", updates.busyWith())
        claude = false
        assertNull(updates.busyWith())
        updates.auto(false)
        assertFalse(dev.omalauncher.LauncherUpdates(context) { false }.auto)
        updates.auto(true)
    }

    /** What a program said in the user's name ("[Мак] …") is shown as that program's, not as the user's. */
    private fun from() {
        assertEquals("Мак" to "✅ готово: сайт выложен", dev.omalauncher.chat.ChatFrom.of("[Мак] ✅ готово: сайт выложен"))
        assertNull(dev.omalauncher.chat.ChatFrom.of("[x] купить хлеб"))
        assertNull(dev.omalauncher.chat.ChatFrom.of("Почему [Мак] молчит?"))
        assertEquals(13, dev.omalauncher.chat.ChatFrom.refAt("✅ готово: \"А\" [R-1]"))
        assertEquals(-1, dev.omalauncher.chat.ChatFrom.refAt("смотри [оба варианта]"))
        assertEquals(13, dev.omalauncher.chat.ChatFrom.refAt("✅ готово: \"А\" [R-1] (00:22)"))
        val s = opened()
        s.items += ChatItem.User(9001, "[Мак] ⚠️ не получилось: \"Медицинские ключи и «Butun vaqt» → «Rekord»\" [R-20261207-1342-med]", emptyList(), at = now)
        s.items += ChatItem.Reply(9002, "Это старая ошибка: выкладка упала ещё вчера, когда у Мака пропала сеть. Поставил задачу заново, итог пришлю.", at = now)
        s.items += ChatItem.User(9003, "[Расписание] Вечерний разбор. Сначала mozg.sh pull и правила разбора, потом итоги дня: траты, еда, сон, тренировки, что сделано по целям и что перенести на завтра. Спроси только то, чего нет в заметках, и запиши ответы в дневную заметку.", emptyList(), at = now)
        s.items += ChatItem.User(9004, "Ок, спасибо", emptyList(), at = now)
        shot("276-from-program") { App() }
    }

    private fun checklist() {
        val home = File(context.filesDir, "arch/root/claude")
        drawnPicture(File(home, "road1.png"), 540, 1200, 0xFF5B6B7A)
        drawnPicture(File(home, "road2.png"), 540, 1200, 0xFF6B7A5B)
        val s = opened()
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"$WORK","permissionMode":"auto"}"""))

        fun does(
            id: String,
            tool: String,
            input: JSONObject,
            done: Boolean = true,
        ) {
            s.read(JSONObject().put("type", "assistant").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_use").put("id", id).put("name", tool).put("input", input)))))
            if (done) s.read(JSONObject().put("type", "user").put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "tool_result").put("tool_use_id", id).put("content", "ok")))))
        }
        stream(s, """{"type":"message_start"}""")
        val plan = "mcp__ccd_turn__update_plan"
        val items = JSONArray()
        listOf("Найти комментарии к вопросам" to "in_progress", "Разобраться с номером машины №1279" to "pending", "Исправить картинку №1279" to "pending", "Показать и залить по слову" to "pending", "Разобрать три комментария про знаки" to "pending").forEach { (what, how) -> items.put(JSONObject().put("content", what).put("status", how)) }
        does("c1", plan, JSONObject().put("items", items).put("scope", "continuation"))
        does("c2", "Read", JSONObject().put("file_path", "/root/claude/road1.png"))
        does("c3", plan, JSONObject().put("advance", true))
        does("c4", "Read", JSONObject().put("file_path", "/root/claude/road2.png"))
        does("c5", "Bash", JSONObject().put("command", "grep -rn 1279 questions/").put("description", "Найти вопрос №1279"), done = false)
        val shown = TurnRows().of(s.items.toList(), true).filterIsInstance<dev.omalauncher.ui.chat.TurnRow.Plan>().single()
        assertEquals(listOf(ChatChecklist.State.Done, ChatChecklist.State.Now, ChatChecklist.State.Next, ChatChecklist.State.Next, ChatChecklist.State.Next), shown.lines.map { it.state })
        // The app's other way: what's done and where it starts, counted from 1.
        val moved = ChatChecklist.of(sequenceOf(ChatStep("x", Act(Act.Verb.Plan), "done: 2, 3\nstart: 4")), shown.lines)!!
        assertEquals(listOf(ChatChecklist.State.Done, ChatChecklist.State.Done, ChatChecklist.State.Done, ChatChecklist.State.Now, ChatChecklist.State.Next), moved.map { it.state })
        // Claude Code's own tasks: numbered as made, moved and dropped by number.
        fun task(
            id: String,
            detail: String,
            result: String = "Updated task",
        ) = ChatStep(id, Act(Act.Verb.Plan), detail, result)
        val tasks =
            ChatChecklist.of(
                sequenceOf(
                    task("t1", "subject: Найти вопрос\ndescription: Где он", "Task #1 created successfully: Найти вопрос"),
                    task("t2", "subject: Исправить\ndescription:\n  status: completed", "Task #2 created successfully: Исправить"),
                    task("t3", "subject: Лишнее", "Task #3 created successfully: Лишнее"),
                    task("t4", "taskId: 1\nstatus: completed"),
                    task("t5", "taskId: 2\nstatus: in_progress"),
                    task("t6", "taskId: 3\nstatus: deleted"),
                ),
            )!!
        assertEquals(listOf(ChatChecklist.State.Done to "Найти вопрос", ChatChecklist.State.Now to "Исправить"), tasks.map { it.state to it.text })
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.shows("Разобраться с номером машины №1279")
            screen.shows("Разобрать три комментария про знаки")
            screen.shows("Найти вопрос №1279")
            screen.picture("246-checklist")
        }
        Palette.apply(LIGHT)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("247-checklist-light")
        }
        Palette.apply(DARK)
        // As the owner's phone has it: the marks stay in the middle of the words' line.
        org.robolectric.RuntimeEnvironment.setFontScale(0.85f)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("248-checklist-small")
        }
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
    }

    /** What ended in the background, and what Claude said to itself of it, doesn't fill the talk: it's in the menu, and in the work that's put away. */
    private fun behindMenu() {
        fun notice(
            id: String,
            how: String,
            about: String,
        ) = "<task-notification>\n<task-id>$id</task-id>\n<status>$how</status>\n<summary>Background command \"$about\" $how (exit code 0)</summary>\n</task-notification>"
        val s =
            openedAs("Новая версия") {
                user("Выпускай", 40)
                say("Выпускаю. Сначала проверки, потом сборка.", 39)
                user(notice("m1x", "completed", "Дождаться проверок"), 30)
                tool("m1", "Bash", JSONObject().put("command", "git push").put("description", "Отправить на сборку"), 30)
                result("m1", "ok", 29)
                say("[quiet] Проверки прошли, идёт сборка.", 29)
                user(notice("m2x", "failed", "Собрать версию"), 20)
                tool("m2", "Edit", JSONObject().put("file_path", "/root/claude/build.txt").put("old_string", "a").put("new_string", "b"), 19)
                result("m2", "ok", 18)
                say("[quiet] Сборка упала на сети, запустил снова.", 18)
                user(notice("m3x", "completed", "Собрать версию ещё раз"), 5)
                say("Обновление готово: **1.16.0.150**.", 4)
            }
        assertEquals(3, s.items.count { it is ChatItem.Woke })
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.shows("Обновление готово")
            screen.shows("Выпускаю")
            for (gone in listOf("Дождаться проверок", "Собрать версию", "Проверки прошли", "Сборка упала")) assertFalse(gone, screen.has(gone))
            screen.picture("257-behind-hidden")
            screen.press("2 действия")
            screen.shows("Проверки прошли")
            screen.shows("Не вышло в фоне: Собрать версию")
            screen.picture("258-behind-unfolded")
            screen.back()
            screen.press("Действия с чатом")
            screen.shows("Закончилось: 3")
            screen.picture("259-behind-menu")
            screen.press("Фоновые задачи")
            screen.shows("Собрать версию ещё раз")
            screen.shows("Не вышло · ")
            assertEquals(emptyList<String>(), screen.nameless())
            screen.picture("260-behind-all")
            screen.press("Дождаться проверок")
            screen.shows("Готово · ")
        }
        // While it goes on, what was before is put away already.
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(9)}","permissionMode":"auto"}"""))
        s.read(JSONObject().put("type", "system").put("subtype", "background_tasks_changed").put("tasks", JSONArray().put(JSONObject().put("task_id", "m4x").put("description", "Следить за журналом"))))
        Palette.apply(LIGHT)
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Действия с чатом")
            screen.shows("Работает: 1 · Закончилось: 3")
            screen.press("Фоновые задачи")
            screen.shows("Следить за журналом")
            screen.picture("261-behind-all-light")
        }
    }

    /** The talk goes on under its heading and the field, and all that's over it is still read. */
    private fun overTalk() {
        val s = opened()

        fun answer() {
            s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"$WORK","permissionMode":"auto"}"""))
            stream(s, """{"type":"message_start"}""")
            stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
        }
        answer()
        for (n in 1..14) stream(s, JSONObject().put("type", "content_block_delta").put("delta", JSONObject().put("type", "text_delta").put("text", "Часть $n: виджет берёт погоду раз в час и хранит последнюю, поэтому без интернета на экране остаётся прежняя, а не пустая плитка.\n\n")).toString())
        s.read(JSONObject().put("type", "result").put("result", "Готово"))

        fun both(
            name: String,
            keyboard: Int = 0,
            by: Float = 1000f,
        ) = LiveScreen(context, out).use { screen ->
            screen.show(keyboard) { App() }
            screen.shows("Часть 14")
            assertTrue("the last words are over the field", screen.y("Часть 14") < screen.y(if (s.suggested == null) "Сообщение" else "Сделай и для узкой плитки"))
            screen.picture("$name-end")
            screen.scroll(by)
            screen.shows("К последнему")
            screen.picture("$name-middle")
            assertEquals(emptyList<String>(), screen.nameless())
        }
        both("250-over")
        both("251-over-keyboard", keyboard = 290)
        Palette.apply(LIGHT)
        both("252-over-light")
        store.keepReady(null, ChatReady("Проверь на узкой плитке", true))
        store.keepReady(null, ChatReady("Собери сводку по почте и задачам", false))
        s.read(JSONObject().put("type", "prompt_suggestion").put("suggestion", "Сделай и для узкой плитки"))
        both("253-over-light-ready")
        Palette.apply(DARK)
        both("254-over-ready")
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        both("255-over-big")
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
        answer()
        s.read(JSONObject("""{"type":"system","subtype":"background_tasks_changed","tasks":[{"task_id":"c1x","description":"Собрать версию для телефона"}]}"""))
        s.draft.edit { replace(0, length, "И для светлой темы") }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.scroll(700f)
            screen.picture("256-over-busy")
        }
    }

    /** What tools were given and gave is for people to read. */
    private fun steps() {
        val edit = dev.omalauncher.chat.toolDetail("Edit", JSONObject().put("file_path", "/root/a.owl").put("old_string", "a\nb\nc").put("new_string", "a\nB\nc"))
        assertEquals("/root/a.owl\n  a\n- b\n+ B\n  c", edit)
        assertEquals(listOf(1, 1), FileChange("", listOf(edit)).let { listOf(it.added, it.removed) })
        assertTrue(dev.omalauncher.chat.toolDetail("Write", JSONObject().put("file_path", "/root/a").put("content", "строка\n".repeat(2000))).endsWith(ChatThread.CUT))
        assertEquals("query: select:Read\nmax_results: 3", dev.omalauncher.chat.toolDetail("ToolSearch", JSONObject("""{"query":"select:Read","max_results":3,"none":"","no":[]}""")))
        val mcp = dev.omalauncher.chat.chatAct("mcp__claude_ai_Notion__search", JSONObject())
        assertEquals("ok: true\nfound:\n  - title: Отчёт\n    path: /a/b\n  - title: План", dev.omalauncher.chat.toolResult("""{"ok":true,"found":[{"title":"Отчёт","path":"/a/b"},{"title":"План"}]}""", mcp))
        // Two of them, or a command's own.
        assertEquals("{\"a\":1}\n{\"b\":2}", dev.omalauncher.chat.toolResult("{\"a\":1}\n{\"b\":2}", mcp))
        val run = dev.omalauncher.chat.chatAct("Bash", JSONObject().put("command", "x"))
        assertEquals("{\"a\":1}", dev.omalauncher.chat.toolResult("{\"a\":1}", run))
        assertEquals("File not found", dev.omalauncher.chat.toolResult("<tool_use_error>File not found</tool_use_error>", run))
        assertEquals("ok", dev.omalauncher.chat.toolResult("\u001b[32mok\u001b[0m\n<system-reminder>о своём</system-reminder>", run))

        fun words(tool: String) = dev.omalauncher.chat.stepWords(context, dev.omalauncher.chat.chatAct(tool, JSONObject()))
        assertEquals("Использует: read mcp resource", words("ReadMcpResource"))
        assertEquals("Меняет расписание", words("CronCreate"))

        fun step(
            tool: String,
            input: JSONObject,
            failed: Boolean = false,
        ) = dev.omalauncher.chat.ChatStep("$tool$input", dev.omalauncher.chat.chatAct(tool, input), dev.omalauncher.chat.toolDetail(tool, input), "ok", failed)

        fun did(vararg steps: dev.omalauncher.chat.ChatStep) = dev.omalauncher.chat.runDone(context, steps.toList()).joinToString { (a, b) -> if (b.isEmpty()) a else "$a [$b]" }

        fun path(name: String) = JSONObject().put("file_path", "/root/$name").put("old_string", "a").put("new_string", "b").put("content", "c")
        val ran = step("Bash", JSONObject().put("command", "x"))
        assertEquals("Создан [b.kt], изменено 2 файла, прочитан [kr.jpg], выполнено 2 команды", did(step("Read", path("kr.jpg")), step("Read", path("a.kt")), ran, step("Edit", path("a.kt")), step("Edit", path("a.kt")), step("Edit", path("c.kt")), step("Write", path("b.kt")), step("Edit", path("b.kt")), ran))
        assertEquals("Прочитано 2 сайта, 1 поиск в интернете", did(step("WebFetch", JSONObject().put("url", "https://a.b/c")), step("WebSearch", JSONObject().put("query", "q")), step("WebFetch", JSONObject().put("url", "https://d.e/c")), step("ToolSearch", JSONObject().put("query", "q"))))
        assertEquals("Выполнена 1 команда, Notion", did(ran, step("Edit", path("a.kt"), failed = true), step("mcp__claude_ai_Notion__search", JSONObject()), step("mcp__claude_ai_Notion__fetch", JSONObject())))

        openedAs("Сборка виджета") {
            user("Собери виджет", 4)
            tool("s1", "Bash", JSONObject().put("command", "cd ~/.config/omalauncher/widgets && owl-check weather.owl --width 320 --theme light > /tmp/out.txt 2>&1; tail -n 3 /tmp/out.txt").put("description", "Проверить виджет"), 4)
            failedResult("s1", "Exit code 1\nweather.owl:12: неизвестное слово paddin", 4)
            tool("s2", "Edit", JSONObject().put("file_path", "/root/.config/omalauncher/widgets/weather.owl").put("old_string", "  size: 4x2\n  paddin: 16").put("new_string", "  size: 4x2\n  padding: 16\n  radius: 24"), 4)
            result("s2", "ok", 4)
            tool("s3", "Bash", JSONObject().put("command", "rm -r ~/.cache/owl").put("description", "Удалить старый кеш"), 4)
            failedResult("s3", "The user said no to this. Don't do it another way: say what you'd do instead, or ask.", 4)
            tool("s4", "mcp__claude_ai_Notion__search", JSONObject().put("query", "погода").put("filters", JSONObject().put("kind", "page")), 4)
            result("s4", """{"found":[{"title":"Погода в виджете","path":"/заметки/погода"}]}""", 4)
        }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("126-steps-folded")
            screen.shows("Изменён weather.owl, выполнена 1 команда, Notion")
            screen.press("выполнена 1 команда")
            screen.press("Проверить виджет")
            screen.picture("127-steps-open")
            screen.shows("Переносить строки")
            assertFalse("a command's lines are whole at first", screen.sees("Не переносить"))
            screen.back()
            screen.press("Notion: ищет")
            screen.picture("128-steps-more")
        }
        // All are there from the first, however many.
        store.current = null
        chats()
        openedAs("Долгая работа") {
            user("Проверь всё", 4)
            for (n in 1..60) {
                tool("m$n", "Bash", JSONObject().put("command", "owl-check $n.owl").put("description", "Проверка номер $n"), 4)
                result("m$n", "ok", 4)
            }
        }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Выполнено 60 команд")
            screen.shows("Проверка номер 1")
            repeat(8) { screen.scroll(-3000f, over = true) }
            screen.shows("Проверка номер 60")
        }
    }

    private fun shades(
        language: String,
        text: String,
    ) = dev.omalauncher.chat.CodeShades.of(language, text).map { it.shade.name.first() + ":" + text.substring(it.from, it.to) }

    /** Code is told apart by its words, quietly, and as it's written. */
    private fun code() {
        assertEquals(listOf("W:val", "T:\"a // b\"", "C:// c"), shades("kotlin", "val x = \"a // b\" // c"))
        assertEquals(listOf("V:@Test", "W:fun", "V:12", "W:in", "V:null", "T:'\\n'"), shades("kt", "@Test fun a(b: B = 12) = b in null + '\\n'"))
        assertEquals(listOf("T:\"\"\"a\n\"b\" \"\"\"", "C:/* в две\nстроки */"), shades("kotlin", "\"\"\"a\n\"b\" \"\"\" + /* в две\nстроки */ x"))
        assertEquals(listOf("C:# don't", "W:def", "T:'''a\nb'''"), shades("python", "# don't\ndef f(x): '''a\nb'''"))
        assertEquals(listOf("W:for", "W:in", "W:do", "V:\$f", "T:\"\$f\"", "W:done"), shades("sh", "for f in *.py; do wc -l \$f; echo \"\$f\" --for a#b; done"))
        assertEquals(listOf("T:\ndon't\n  x", "W:if"), shades("bash", "cat <<'EOF' > a\ndon't\n  x\nEOF\nif x"))
        assertEquals(listOf("W:\"a\"", "T:\"b\"", "W:\"c\"", "V:12", "V:true"), shades("json", "{\"a\": \"b\", \"c\": [12, true]}"))
        assertEquals(listOf("C:# ц", "W:[a.b]", "W:key", "T:\"x # y\"", "C:# z", "W:n", "V:3"), shades("toml", "# ц\n[a.b]\nkey = \"x # y\" # z\nn = 3"))
        assertEquals(listOf("W:on", "W:push", "W:run", "V:true"), shades("yaml", "on:\n  push:\n- run: npm i http://a.b\n  true"))
        assertEquals(listOf("C:<!-- a -->", "W:<a", "V:href", "T:\"b\"", "W:></a>", "W:<style>", "W:color", "V:#fff", "W:</style>"), shades("html", "<!-- a --><a href=\"b\"></a> it's <style>a:hover{color:#fff}</style>"))
        assertEquals(listOf("W:const", "T:`a\n\${b}`"), shades("ts", "const x = `a\n\${b}`"))
        assertEquals(listOf("M:-a", "P:+b"), shades("diff", "-a\n+b\n c"))
        assertTrue(shades("что-то", "val x").isEmpty())
        assertEquals("sh", dev.omalauncher.chat.CodeShades.languageOf("/usr/local/bin/x", "#!/usr/bin/env bash"))
        assertEquals("py", dev.omalauncher.chat.CodeShades.languageOf("/x", "#!/usr/bin/python3 -u"))
        assertNull(dev.omalauncher.chat.CodeShades.languageOf("/x/notes", "Всё"))
        // Whatever it's given, also cut in the middle: in order, within the text, and soon.
        val random = java.util.Random(3)
        val signs = "ab1 \n\"'`/*#<>={}:;-$\\@.ж"
        for (language in listOf("kt", "js", "go", "py", "sh", "json", "sql", "toml", "html", "css", "diff")) {
            repeat(400) {
                val text = String(CharArray(random.nextInt(60)) { signs[random.nextInt(signs.length)] })
                var at = 0
                for (one in dev.omalauncher.chat.CodeShades.of(language, text)) {
                    assertTrue("$language: $text", one.from >= at && one.to > one.from && one.to <= text.length)
                    at = one.to
                }
            }
            val long = (KOTLIN + PYTHON + PAGE).repeat(60).take(40_000)
            val began = System.nanoTime()
            dev.omalauncher.chat.CodeShades.of(language, long)
            val took = (System.nanoTime() - began) / 1_000_000
            println("shades $language ${long.length}: $took ms")
            assertTrue("$language took $took ms", took < 1500)
        }
        // In any theme it can be read, on all it may be on.
        val latte = mapOf("mode" to "light", "background" to "#eff1f5", "foreground" to "#4c4f69", "green" to "#40a02b", "red" to "#d20f39", "magenta" to "#ea76cb")
        for (theme in listOf(DARK, LIGHT, latte, mapOf("mode" to "dark", "background" to "#000000", "foreground" to "#ffffff"), emptyMap())) {
            Palette.apply(theme)
            val tones = dev.omalauncher.ui.chat.Tone.code
            val card = Palette.foreground.copy(alpha = 0.15f).compositeOver(Palette.background)
            val grounds = listOf(Palette.background, card, tones.plusGround.compositeOver(card), tones.minusGround.compositeOver(card), tones.plusGround.compositeOver(Palette.background))
            for (shade in dev.omalauncher.chat.Shade.entries) for (ground in grounds) {
                val c = dev.omalauncher.ui.chat.Tone.contrast(tones.of(shade), ground)
                assertTrue("$shade in $theme: $c", c >= 4.5f)
            }
            for (marked in listOf(tones.plusMark.compositeOver(tones.plusGround.compositeOver(card)), tones.minusMark.compositeOver(tones.minusGround.compositeOver(Palette.background)))) {
                assertTrue("what's other in $theme", dev.omalauncher.ui.chat.Tone.contrast(tones.words, marked) >= 4.5f)
            }
        }
        Palette.apply(DARK)
        openedAs("Код") {
            user("Покажи на примерах", 4)
            say("Список на Kotlin:\n\n```kotlin\n$KOTLIN```\n\nТо же на Python:\n\n```python\n$PYTHON```", 3)
        }
        shot("140-code") { App() }
        store.current = null
        chats()
        Palette.apply(LIGHT)
        openedAs("Код") {
            user("Ещё", 4)
            say("```html\n$PAGE```\n\n```toml\n$SETTINGS```\n\n```sh\n$COMMAND```", 3)
        }
        shot("141-code-light") { App() }
        Palette.apply(DARK)
        // While it's written, what's there has its colors.
        val s = working()
        stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            for (part in ("Вот:\n\n```kotlin\n" + KOTLIN.repeat(8)).chunked(400)) {
                stream(s, JSONObject().put("type", "content_block_delta").put("delta", JSONObject().put("type", "text_delta").put("text", part)).toString())
                screen.pass(2)
            }
            screen.pass()
            assertTrue(screen.has("Catalog"))
        }
    }

    /** A list of nearly a hundred, a file to read, and the one after it. */
    private fun manyChanges() {
        // Numbers, and what's hidden between.
        val was = List(60) { "строка $it" }
        val now = was.toMutableList().apply {
            this[20] = "строка двадцать"
            add(40, "новая")
        }
        val d = LineDiff.of(was.joinToString("\n"), now.joinToString("\n"))
        val lines = dev.omalauncher.chat.diffLines(d.numbered.lines(), "/a.txt")
        assertEquals(listOf(21 to 0, 0 to 21, 0 to 41), lines.filter { it.mark in "+-" }.map { it.before to it.now })
        assertTrue(dev.omalauncher.chat.fits(lines, now))
        assertFalse(dev.omalauncher.chat.fits(lines, was))

        fun rows(
            file: List<String>?,
            more: Map<Int, Int> = emptyMap(),
        ) = dev.omalauncher.chat.openedRows(0, lines, file, more)

        fun hidden(rows: List<dev.omalauncher.chat.DiffRow>) = rows.filterIsInstance<dev.omalauncher.chat.DiffRow.Hidden>().map { it.count }
        assertEquals(listOf(18, 15), hidden(rows(null)))
        assertEquals(listOf(18, 15, 18), hidden(rows(now)))
        assertEquals(listOf(6, 18), hidden(rows(now, mapOf(0 to 1, 1 to 1))))
        // With all of it open it's the file, each line with its numbers.
        val open = rows(now, mapOf(0 to 9, 1 to 9, 2 to 9))
        val whole = open.map { (it as dev.omalauncher.chat.DiffRow.Line).line }
        assertEquals(now, whole.filter { it.mark != '-' }.map { it.text })
        assertEquals((1..61).toList(), whole.filter { it.mark != '-' }.map { it.now })
        assertEquals((1..60).toList(), whole.filter { it.mark != '+' }.map { it.before })
        assertEquals(open.size, open.map { it.key }.toSet().size)

        // What's other in a line, and nothing where all of it is.
        fun other(
            a: String,
            b: String,
        ) = dev.omalauncher.chat.wordsChanged(a, b)?.let { (x, y) -> x.map { a.substring(it) } to y.map { b.substring(it) } }
        assertEquals(listOf("28") to listOf("36"), other("  size: 28.sp", "  size: 36.sp"))
        assertEquals(emptyList<String>() to listOf(", bold"), other("text(size)", "text(size, bold)"))
        assertNull(other("val a = 1", "return list.first()"))

        fun one(path: String) = FileChange(path, emptyList(), added = 1, removed = 0)
        val groups = dev.omalauncher.ui.chat.groups(List(20) { one("/root/a/src/ui/F$it.kt") } + List(5) { one("/root/a/src/data/D$it.kt") } + one("/root/a/README.md") + one("/etc/hosts") + one("/root/b/x.sh"))
        assertEquals(listOf("/root/a" to 1, "/root/a/src/data" to 5, "/root/a/src/ui" to 20, "" to 2), groups.map { it.folder to it.files.size })
        // What changed last is first.
        assertEquals(listOf("/root/b", "/root/a"), dev.omalauncher.ui.chat.groups(List(13) { one("/root/a/F$it.kt") } + List(13) { one("/root/b/F$it.kt").copy(at = 5) }).map { it.folder })
        assertEquals(listOf("/root/a/src/ui"), dev.omalauncher.ui.chat.groups(List(3) { one("/root/a/src/ui/F$it.kt") }).map { it.folder })

        val s = opened()
        val item = s.items.filterIsInstance<ChatItem.User>().last()
        val home = File(context.filesDir, "arch/root/claude/shop")
        val places = listOf("app/src/main/kotlin/shop/ui" to 31, "app/src/main/kotlin/shop/data" to 22, "app/src/main/kotlin/shop/pay" to 14, "server/api" to 17, "server" to 2, "docs" to 6, "app" to 1)
        val all = places.flatMap { (dir, n) -> (1..n).map { File(home, "$dir/${NAMES[it % NAMES.size]}$it.${if (dir.startsWith("server")) "py" else "kt"}") } }
        for (f in all) {
            f.parentFile!!.mkdirs()
            f.writeText(if (f.extension == "py") PYTHON.repeat(3) else KOTLIN.repeat(3))
        }
        var sent = false
        store.undo.begin(this, item.uuid, false) { sent = true }
        settle { sent }
        for (f in all) {
            f.writeText(
                f
                    .readText()
                    .replaceFirst("limit: Int = 20", "limit: Int = 50")
                    .replaceFirst("    return out\n", "    out.sort(key=lambda one: one[\"price\"])\n    return out\n")
                    .replaceFirst("items.filter { it.price > 0 }", "items.filter { it.price > 0 && it.inStock }.sortedBy { it.price }"),
            )
        }
        File(home, "app/old.kt").writeText("x\n")
        val picture = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        File(home, "docs/cover.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        store.undo.end(this, false)
        s.lookAtMade(item.uuid)
        settle { s.made[item.uuid] != null }
        assertEquals(95, s.made[item.uuid]!!.size)
        LiveScreen(context, out).use { screen ->
            screen.show { Over { Changes(store, s, item.uuid) {} } }
            screen.shows("95 файлов")
            screen.picture("142-changes-many")
            screen.press("data")
            screen.shows("Order1.kt")
            screen.picture("143-changes-folder")
            screen.press("Order1.kt")
            screen.shows("из 95")
            screen.shows("inStock")
            screen.picture("144-changes-file")
            screen.press("Ещё строк")
            screen.press("Следующий")
            screen.shows("Order8.kt")
            screen.picture("145-changes-next")
            screen.drag(0.2f, 0.7f, byX = 0.6f)
            screen.pass(40)
            screen.shows("12 из 95")
            screen.press("Следующий")
            screen.shows("13 из 95")
            screen.press("Действия с файлом")
            screen.picture("146-changes-menu")
            screen.press("Переносить строки")
            screen.press("Копировать путь")
            Palette.apply(LIGHT)
            screen.pass()
            screen.picture("147-changes-unwrapped-light")
            Palette.apply(DARK)
            dev.omalauncher.ui.chat.DiffLook.wraps = true
        }
    }

    private fun drawnPicture(
        file: File,
        width: Int,
        height: Int,
        color: Long,
    ) {
        val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        b.eraseColor(color.toInt())
        // Its top can be told.
        Canvas(b).drawRect(0f, 0f, width / 2f, height / 4f, android.graphics.Paint().apply { this.color = 0xFFFFFFFF.toInt() })
        file.parentFile!!.mkdirs()
        file.outputStream().use { b.compress(if (file.extension == "jpg") Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun pictures() {
        val home = File(context.filesDir, "arch/root/claude")
        drawnPicture(File(home, "Экран (1).png"), 540, 1200, 0xFF356859)
        drawnPicture(File(home, "b.png"), 900, 600, 0xFFB5651D)
        drawnPicture(File(home, "c.png"), 600, 600, 0xFF4C6FA5)
        drawnPicture(File(home, "long.png"), 300, 6000, 0xFF8E5572)
        drawnPicture(File(home, "icon.png"), 48, 48, 0xFF8E5572)
        // A camera's: which side is up is written beside it.
        val photo = File(home, "photo.jpg")
        drawnPicture(photo, 800, 600, 0xFF356859)
        android.media.ExifInterface(photo.path).apply {
            setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6")
            saveAttributes()
        }
        assertEquals(androidx.compose.ui.unit.IntSize(600, 800), dev.omalauncher.ui.chat.pictureSize(photo))
        val turned = dev.omalauncher.ui.chat.pictureOf(photo, 400, 16L * 1024 * 1024)!!
        assertTrue("the right way up", turned.height > turned.width)
        assertNull(dev.omalauncher.ui.chat.pictureSize(File(home, "нет.png")))
        // One too big for all of it to be shown is shown smaller.
        assertTrue(dev.omalauncher.ui.chat.pictureOf(File(home, "long.png"), 400, 1024L * 1024) != null)
        val (w, h) = dev.omalauncher.ui.chat.roomFor(androidx.compose.ui.unit.IntSize(300, 6000), 2.5f)
        assertTrue("$w × $h", w >= 96f && h <= 260f)
        File(home, "big.log").writeText("a".repeat(1_100_000))
        assertEquals(dev.omalauncher.ui.chat.FileKind.Other, dev.omalauncher.ui.chat.fileKind(File(home, "big.log"), "big.log"))
        val asked =
            openedAs("Картинки") {
                user("Нарисуй варианты", 4)
                say(
                    "Три варианта:\n\n![первый](/root/claude/Экран (1).png)\n![второй](/root/claude/b.png)\n\n![третий](/root/claude/c.png)\n\nДлинная страница:\n\n![](/root/claude/long.png)\n\n" +
                        "Снимок и то, чего нет:\n\n![](/root/claude/photo.jpg)\n![](/root/claude/gone.png)",
                    3,
                )
            }
        asked.items.add(ChatItem.User(-40, "Вот мои", listOf("/root/claude/photo.jpg", "/root/claude/b.png", "/root/claude/c.png", "/root/claude/icon.png")))
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.picture("148-pictures")
            screen.press("Экран (1).png")
            screen.shows("1 из 6")
            screen.shows("Сохранить")
            screen.drag(0.8f, 0.5f, byX = -0.6f)
            screen.pass(40)
            screen.shows("2 из 6")
            // Bigger, it's moved by the finger, and only at its side is it on to the next one.
            screen.drag(0.5f, 0.5f)
            screen.drag(0.5f, 0.5f)
            screen.pass(40)
            screen.drag(0.6f, 0.5f, byX = -0.3f)
            screen.pass(40)
            screen.shows("2 из 6")
            screen.picture("149-picture-whole")
            screen.drag(0.8f, 0.5f, byX = -0.7f)
            screen.pass(40)
            screen.drag(0.8f, 0.5f, byX = -0.6f)
            screen.pass(40)
            screen.shows("3 из 6")
            // A touch puts the buttons away, and gives them back.
            screen.drag(0.5f, 0.5f)
            screen.pass(40)
            assertFalse(screen.has("3 из 6"))
            screen.drag(0.5f, 0.5f)
            screen.pass(40)
            screen.shows("3 из 6")
            screen.drag(0.5f, 0.4f, byY = 0.03f)
            screen.pass(40)
            screen.shows("3 из 6")
            screen.drag(0.5f, 0.4f, byY = 0.4f)
            screen.pass(40)
            assertFalse("pulled down, it's gone", screen.has("3 из 6"))
            // It grows out of its place, and goes back into it; a finger takes it along.
            screen.press("b.png", frames = 2)
            screen.picture("264-picture-comes")
            screen.pass(1)
            screen.picture("265-picture-comes-on")
            screen.pass()
            screen.shows("2 из 4")
            screen.drag(0.5f, 0.4f, byX = 0.15f, byY = 0.3f) { screen.picture("266-picture-pulled") }
            screen.pass(1)
            screen.picture("267-picture-goes")
            screen.pass()
            assertFalse(screen.has("2 из 4"))
            screen.picture("268-picture-back")
            // One's own are small, and one that's gone is said as any file.
            asked.items.add(ChatItem.User(-41, "И ещё один снимок, тут съехало", listOf("/root/claude/Экран (1).png")))
            asked.items.add(ChatItem.User(-42, "", listOf("/root/claude/b.png", "/root/claude/пропал.png")))
            asked.files += "/root/claude/c.png"
            screen.pass(60)
            for (room in 200..400) {
                val side = dev.omalauncher.ui.chat.ownSide(9, room.toFloat())
                assertTrue("$room: $side", side in 52f..80f)
            }
            assertEquals(80f, dev.omalauncher.ui.chat.ownSide(3, 260f))
            screen.picture("269-own-pictures")
        }
        val gone = openedAs("Файла нет") { say("Посмотрел.", 3) }
        gone.items.add(ChatItem.User(-50, "", listOf("/root/claude/пропал.png", "/root/claude/пропал.pdf", "/root/claude/big.log")))
        // Looked into, one that isn't there is made here, empty: so it's another name than above.
        assertNull(store.file("/root/claude/пропал.png"))
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.pass(60)
            screen.picture("271-gone")
            screen.shows("Файла уже нет")
            screen.shows("МБ")
        }
    }

    /** A picture Claude looked at is there as it was, though its file is gone or was drawn over since. */
    private fun seenPictures() {
        val home = File(context.filesDir, "arch/root/claude")

        fun drawn(color: Long): String {
            val f = File(home, "tmp.png")
            drawnPicture(f, 540, 1200, color)
            return android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP).also { f.delete() }
        }
        val long = "/root/claude/1796402464486-Screenshot_20261204-214057_omalauncher.png"
        val s =
            openedAs("Снимки экрана") {
                user("Проверь на телефоне", 9)
                tool("g1", "Read", JSONObject().put("file_path", "/root/claude/ekran.png"), 8)
                picture("g1", drawn(0xFF356859), 8)
                tool("g2", "Read", JSONObject().put("file_path", "/root/claude/ekran.png"), 7)
                picture("g2", drawn(0xFFB5651D), 7)
                tool("g3", "Read", JSONObject().put("file_path", long), 6)
                picture("g3", drawn(0xFF4C6FA5), 6)
                say("Всё ровно:\n\n![](/root/claude/ekran.png)", 5)
            }
        // Drawn over since: it isn't what was seen.
        drawnPicture(File(home, "ekran.png"), 540, 1200, 0xFF8E5572)
        File(home, "ekran.png").delete()
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            settle { store.seen.there("g2", "/root/claude/ekran.png") != null }
            screen.pass()
            screen.picture("262-seen-answer")
            assertFalse("the answer's is there", screen.has("Файла уже нет"))
            drawnPicture(File(home, "ekran.png"), 540, 1200, 0xFF8E5572)
            screen.press("3 действия")
            screen.pass()
            settle { listOf("g1", "g2").all { store.seen.there(it, "/root/claude/ekran.png") != null } && store.seen.there("g3", long) != null }
            screen.pass()
            screen.shows("Screenshot_20261204")
            assertFalse(screen.has("1796402464486"))
            screen.picture("263-seen-steps")
        }
        val seen = listOf("g1", "g2").map { BitmapFactory.decodeFile(store.file(store.seen.there(it, "/root/claude/ekran.png")!!)!!.path).getPixel(500, 1100) }
        assertEquals(listOf(0xFF356859.toInt(), 0xFFB5651D.toInt()), seen)
        assertNull(store.seen.take(store.transcript(s.id!!)!!, "нет", "/root/claude/ekran.png"))
    }

    /** Text twice as big as Android's usual on a narrow phone: nothing may be cut off that can't be read elsewhere. */
    private fun biggest() {
        org.robolectric.RuntimeEnvironment.setQualifiers("+w320dp-h700dp")
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        val s = opened()
        val item = s.items.filterIsInstance<ChatItem.User>().first()
        shot("50-big-chat") { App() }
        shot("51-big-limits") { Over { Limits(store, s) {} } }
        shot("52-big-details") { Over { Details(s, {}, {}) {} } }
        shot("53-big-changes") { Over { Changes(store, s, item.uuid) {} } }
        shot("54-big-plan") { Over { PlanSheet(store, ChatPlan("morning", "Утренняя сводка", "Собери утреннюю сводку", days = emptySet())) {} } }
        shot("55-big-message") { Over { MessageMenu(s, item, {}, {}, {}, {}) {} } }
        store.show(null)
        shot("56-big-list") { App() }
        val answered = File(context.filesDir, "arch/root/.claude/projects/-root-claude/${id(2)}.jsonl").readLines().last { "\"assistant\"" in it }.let { JSONObject(it).getString("uuid") }
        store.keepSuggested(id(2), "Проверь, как новая версия ведёт себя после перезагрузки", answered)
        store.unread = setOf(id(3))
        shot("312-big-tasks", long = true) { dev.omalauncher.ui.chat.TasksScreen(store, onPlan = {}) }
        store.unread = emptySet()
        val w = working()
        asks(w, "Bash", JSONObject().put("command", "rm -r ~/.cache/old-widgets").put("description", "Удалить старый кеш"), """[{"type":"addRules"}]""")
        shot("57-big-permission") { App() }
        w.asks.clear()
        asks(w, "AskUserQuestion", JSONObject("""{"questions":[{"question":"Какой размер плитки сделать основным?","options":[{"label":"4×2","description":"Шире, влезает прогноз на три дня"},{"label":"2×2","description":"Только температура и значок"}]}]}"""))
        w.asks.single().picks[0] = listOf("4×2")
        shot("139-big-question") { App() }
        // Fork: without a connection.
        store.openSaved(store.saved.first { it.id == id(2) })
        val waiting = store.current!!
        settle { waiting.items.isNotEmpty() }
        store.net.lost()
        waiting.sendWords("Проверь плитку на узком экране")
        shot("160-big-held") { App() }
        waiting.stopWaiting()
        waiting.draft.edit { replace(0, length, "") }
        waiting.read(JSONObject("""{"type":"result","is_error":true,"result":"API Error: Can't reach the API server (ENOTFOUND)"}"""))
        shot("164-big-offline") { App() }
        waiting.goOnLater()
        shot("165-big-planned") { App() }
        waiting.stopWaiting()
        store.net.found()
        w.asks.clear()
        asks(w, "Bash", JSONObject().put("command", "rm -r ~/.cache/old-widgets").put("description", "Удалить старый кеш"), """[{"type":"addRules"}]""")
        org.robolectric.RuntimeEnvironment.setQualifiers("+w320dp-h900dp")
        shot("60-big-permission-taller") { App() }
        // The bottom of what's longer than the screen.
        org.robolectric.RuntimeEnvironment.setQualifiers("+w320dp-h1500dp")
        shot("58-big-plan-whole") { Over { PlanSheet(store, ChatPlan("morning", "Утренняя сводка", "Собери утреннюю сводку", days = emptySet())) {} } }
        shot("59-big-details-whole") { Over { Details(w, {}, {}) {} } }
    }

    /** What's written, how it's seen while it is, and what goes with it. */
    private fun writing() {
        fun said(
            text: String,
            cursor: Int?,
            words: String,
        ): String {
            val field = androidx.compose.foundation.text.input.TextFieldState(text, androidx.compose.ui.text.TextRange(cursor ?: 0))
            field.put(spoken(field, cursor != null, words))
            return field.text.substring(0, field.selection.start) + "|" + field.text.substring(field.selection.start)
        }
        assertEquals("Сделай|", said("", null, " Сделай "))
        assertEquals("Сделай значок|", said("Сделай", null, "значок"))
        assertEquals("Сделай большой| значок", said("Сделай значок", 6, "большой"))
        assertEquals("Сделай большой| значок", said("Сделай значок", 7, "большой"))
        assertEquals("Сделай значок|, потом проверь", said("Сделай, потом проверь", 6, "значок"))
        assertEquals("Сделай|", said("Сделай", 6, ""))

        val names = listOf("compact", "context", "code-review", "security-review", "recap")
        val about = mapOf("compact" to "Сжать разговор", "recap" to "Итог чата")

        fun offered(
            typed: String,
            vararg used: String,
        ) = best(names, used.toList(), { it }) { fit(typed, it, about[it].orEmpty()) }
        assertEquals(names, offered(""))
        assertEquals(listOf("recap", "compact"), offered("", "recap").take(2))
        assertEquals(listOf("context", "compact", "code-review"), offered("co", "context").take(3))
        assertEquals(listOf("code-review", "security-review"), offered("rev"))
        assertEquals(listOf("compact"), offered("сжа"))
        assertEquals(listOf("code-review"), offered("crev"))
        assertEquals(emptyList<String>(), offered("xyz"))
        val paths = listOf("README.md", "widgets/weather.owl", "web/index.html")
        assertEquals(listOf("widgets/weather.owl", "web/index.html"), best(paths, emptyList(), { it }) { fitPath("we", it) })
        assertEquals(listOf("widgets/weather.owl"), best(paths, emptyList(), { it }) { fitPath("wthr", it) })
        for (n in 1..20) Picked.add(context, "test", "$n")
        Picked.add(context, "test", "15")
        assertEquals(listOf("15", "20", "19"), Picked.of(context, "test").take(3))
        assertEquals(12, Picked.of(context, "test").size)

        // More than the field shows, and what's being said is in sight.
        shot("157-heard") {
            Box(Modifier.fillMaxSize().background(Palette.background).padding(top = 80.dp)) {
                dev.omalauncher.ui.chat.Heard(dev.omalauncher.ui.chat.Spoken(LONG_MESSAGE + "\n" + LONG_MESSAGE, 315, 315, "и сразу скажи словами, что изменилось в каждой плитке"), "Слушаю…", false, Modifier.padding(16.dp)) {}
            }
        }
        val nameless = ArrayList<String>()
        org.robolectric.RuntimeEnvironment.setQualifiers("+w360dp-h800dp")
        try {
            var s = opened()
            LiveScreen(context, out).use { screen ->
                screen.show(keyboard = 290) { App() }
                nameless += screen.nameless()
                assertFalse(screen.has("На весь экран"))
                val line = screen.y("Сообщение")
                screen.type(LONG_MESSAGE)
                assertTrue(screen.y("Отправить") >= line)
                screen.shows("На весь экран")
                screen.picture("150-long-message")
                val there = screen.y("Сделал: было 28")
                screen.press("На весь экран")
                screen.shows("Первое: погода")
                screen.picture("151-long-whole")
                screen.press("Свернуть")
                assertEquals("the talk is where it was", there, screen.y("Сделал: было 28"), 1f)

                // As much as that at once is a file, and what was written stays.
                val before = s.draft.text.toString()
                screen.type("строка журнала\n".repeat(400))
                settle { s.files.size == 1 }
                assertEquals(before, s.draft.text.toString())
                assertTrue(s.files.single(), s.files.single().endsWith("-Вставка.txt"))
                assertEquals("строка журнала\n".repeat(400), store.file(s.files.single())!!.readText())

                // Dictated: thrown away, then sent with what's written.
                s.draft.edit { replace(0, length, "Поправь отступы") }
                s.files.clear()
                screen.pass()
                screen.press("Надиктовать")
                screen.shows("Отмена")
                nameless += screen.nameless()
                screen.picture("153-dictating")
                screen.press("Отмена")
                assertEquals("Поправь отступы", s.draft.text.toString())
                screen.press("Надиктовать")
                screen.press("Закончить диктовку")
                screen.shows("Дописываю")
                dev.omalauncher.voice.Speech.spoken("и проверь")
                screen.pass()
                assertEquals("Поправь отступы и проверь", s.draft.text.toString())
                val sent = s.said
                screen.press("Надиктовать")
                screen.press("Отправить")
                assertEquals("it waits for the last words", "Поправь отступы и проверь", s.draft.text.toString())
                dev.omalauncher.voice.Speech.spoken("на плитке")
                screen.pass()
                assertEquals("sent once, with them", sent + 1, s.said)
                // There's no Claude here to take it, so it's in the field again.
                settle { !s.busy }
                assertEquals("Поправь отступы и проверь на плитке", s.draft.text.toString())
            }

            Palette.apply(LIGHT)
            store.show(null)
            chats()
            Palette.apply(LIGHT)
            s = opened()
            val dir = File(context.filesDir, "arch/root/Downloads/chat").apply { mkdirs() }
            val picture = Bitmap.createBitmap(300, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF305070.toInt()) }
            File(dir, "1796318590829-Экран.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            File(dir, "1796318590830-Отчёт за ноябрь.pdf").writeText("x".repeat(120_000))
            s.files += listOf("/root/Downloads/chat/1796318590829-Экран.png", "/root/Downloads/chat/1796318590830-Отчёт за ноябрь.pdf")
            LiveScreen(context, out).use { screen ->
                screen.show(keyboard = 290) { App() }
                screen.type("Сравни")
                screen.pass(60)
                nameless += screen.nameless()
                screen.picture("152-attached-light")
                screen.press("Убрать: Экран.png")
                assertEquals(1, s.files.size)
                screen.press("Opus 5.5")
                screen.shows("Глубина размышлений")
                screen.picture("154-model-light")
                nameless += screen.nameless()
            }
            // Only over an empty field is it said how full the context is.
            s.draft.edit { replace(0, length, "") }
            s.files.clear()
            store.show(null)
            s = filledTo(880_000)
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.shows("Контекст заполнен на 88%")
                screen.picture("155-context-nearly-light")
                screen.press("Что делать")
                screen.shows("Сжать контекст")
                screen.picture("156-context-full-light")
                nameless += screen.nameless()
            }
        } finally {
            org.robolectric.RuntimeEnvironment.setQualifiers("+w384dp-h857dp")
        }
        assertEquals(emptyList<String>(), nameless)
    }

    /** The chat as it is with so much in its context, of a million. */
    private fun filledTo(tokens: Int): ChatSession {
        val file = store.saved.first { it.id == WORK }.file
        val line = JSONObject(file.readLines().last { "\"type\":\"assistant\"" in it })
        file.appendText(line.put("parentUuid", line.getString("uuid")).put("uuid", "context-$tokens").apply { getJSONObject("message").put("model", "claude-opus-5-5").put("usage", JSONObject("""{"input_tokens":$tokens,"output_tokens":0}""")) }.toString() + "\n")
        store.learnRoom("claude-opus-5-5[1m]", 1_000_000, ChatWho.Claude)
        store.refresh()
        return opened().also { s -> settle { s.context100 == tokens / 10_000 } }
    }

    /** Another launcher over the same files, as after its update. */
    private fun anew(count: Int) {
        store = ChatStore(context, Proot(context, launcherBinds(context)))
        store.patience = 0
        store.shown = true
        settle { store.listed && store.saved.size == count }
    }

    @Composable
    private fun Listed(
        word: String = "",
        folder: String? = null,
        from: Int = 0,
    ) = Box(Modifier.fillMaxSize().background(Palette.background)) {
        dev.omalauncher.ui.chat.ChatList(
            store,
            androidx.compose.runtime.remember { androidx.compose.foundation.text.input.TextFieldState(word) },
            androidx.compose.foundation.lazy.rememberLazyListState(from),
            androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(folder) },
        ) {}
    }

    /** The list with what was written and not sent, hundreds of chats, and what's found in them. */
    private fun listed() {
        val prefs = context.getSharedPreferences("chat", Context.MODE_PRIVATE)
        prefs.edit().putString("draft:", "Придумай имя для нового виджета").putString("draft:" + id(2), ChatThread.FILES_MARK + "/root/Downloads/chat/1796299049823-Отчёт.pdf").commit()
        anew(5)
        assertEquals(setOf("", id(2)), store.drafts.keys)
        store.schedule.goOnAt(id(3), "Расходы за ноябрь", "/root", now + 3_600_000L)
        store.mark(id(4), false)
        assertEquals(setOf(id(4)), store.unread)
        // A new chat's words stay though another chat was opened since.
        opened()
        store.show(null)
        store.shown = false
        store.shown = true
        assertEquals("Придумай имя для нового виджета", store.drafts[""])
        shot("110-list-drafts") { Listed() }
        assertEquals("Придумай имя для нового виджета", store.openNew().draft.text.toString())
        store.current!!.draft.edit { replace(0, length, "") }
        store.show(null)
        store.shown = false
        assertFalse("" in store.drafts || prefs.contains("draft:"))
        store.shown = true
        store.mark(id(4), true)
        assertTrue(store.unread.isEmpty())
        store.schedule.dropGoOn(id(3))

        // One being deleted isn't back for a moment, and nothing of it stays: nor is anything else gone.
        val gone = store.saved.first { it.id == id(3) }
        shot("105-delete") { Over { dev.omalauncher.ui.chat.Delete(store, gone) {} } }
        val claude = File(context.filesDir, "arch/root/.claude")
        val his = listOf("projects/-root/${id(3)}/subagents/agent-x.jsonl", "file-history/${id(3)}/a@v1", "projects/-root-claude/${id(3)}.jsonl").map { File(claude, it) }
        val others = listOf("projects/-root/${id(4)}/subagents/agent-x.jsonl", "file-history/${id(4)}/a@v1").map { File(claude, it) }
        for (f in his + others) f.apply { parentFile!!.mkdirs() }.writeText("{}\n")
        prefs.edit().putString("options:" + id(3), "auto||").commit()
        store.refresh()
        store.delete(gone)
        settle {
            assertTrue(store.saved.none { it.id == gone.id })
            his.none { it.exists() } && !gone.file.exists()
        }
        assertTrue("another chat's are gone", others.all { it.isFile })
        assertTrue(prefs.all.keys.none { it.endsWith(id(3)) })
        // The chosen folder's only chat was that one, and its chip is gone too.
        shot("111-folder-gone") { Listed(folder = "/root") }
        chat(id(3), "Расходы за ноябрь", 60 * 20) {
            user("Сколько ушло на такси?", 60 * 20 + 1)
            say("1 240 000 сум.", 60 * 20)
        }
        store.refresh()
        settle { store.saved.size == 5 }
        store.openId(id(77))
        settle { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == context.getString(R.string.chat_gone) }

        val topics = listOf("Рецепт плова", "Ремонт велосипеда", "Письмо в банк", "План поездки", "Заметки с урока")
        for (n in 10..199) {
            chat(id(n), topics[n % 5] + " $n", 60 * 24 * n / 2) {
                user("Вопрос $n", 60 * 24 * n / 2 + 1)
                say(if (n == 199 || n == 40) "На полке стоит синий чайник, а рядом с ним сахарница и чашки." else "Ответ $n", 60 * 24 * n / 2)
            }
        }
        store.refresh()
        settle { store.saved.size == 80 }
        assertTrue(store.hasOlder)
        shot("112-list-months") { Listed(from = 66) }
        store.search("синий чайник")
        settle { store.found("синий чайник") }
        assertFalse(store.hasOlder)
        assertEquals(195, store.saved.size)
        assertEquals(setOf(id(40), id(199)), store.hits.keys)
        assertEquals(195, store.readToFind)
        // Back from a chat found, nothing is read again, nor goes away meanwhile.
        store.search("синий чайник")
        assertEquals(2, store.hits.size)
        settle { store.found("синий чайник") }
        assertEquals(0, store.readToFind)
        // A letter more is looked for where the rest was.
        store.search("синий чайник, а")
        assertEquals(2, store.hits.size)
        settle { store.found("синий чайник, а") }
        assertEquals(2, store.readToFind)
        assertEquals(2, store.hits.size)
        store.search("чайник")
        settle { store.found("чайник") }
        shot("113-found-in-list") { Listed("чайник") }
        Palette.apply(LIGHT)
        // Typed, it's looked for by itself, a moment later by the real clock; the second picture is of when that's over.
        shot("114-not-found", Touch(500f, 1500f, long = true)) { Listed("самовар", "/root") }
        assertEquals("самовар", store.sought)
        settle { store.found("самовар") }
        shot("114-not-found", long = true) { Listed("самовар", "/root") }
        Palette.apply(DARK)
        store.receive(emptyList(), "https://example.com/recipe Плов на четверых", null, this)
        shot("115-share-many") { App() }
        store.drop()

        assertEquals("Сделал: было 28", store.around("Сделал: было 28", 8, 4))
        assertEquals("…и увидел синий чайник на полке", store.around("Вчера вечером я шёл домой и увидел **синий** чайник на\nполке", 45, 6))
        val today = java.time.YearMonth.now()
        assertEquals(today.minusMonths(3), dev.omalauncher.ui.chat.sectionOf(today.minusMonths(3).atDay(5).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()))
        assertEquals(R.string.chat_today, dev.omalauncher.ui.chat.sectionOf(System.currentTimeMillis()))
        assertEquals(mapOf("/root/a/app" to "a/app", "/root/b/app" to "b/app", "/root/claude" to "claude"), dev.omalauncher.ui.chat.folderNames(listOf("/root/a/app", "/root/b/app", "/root/claude")))
    }

    /** A task's file with a mistake is told of, and nothing written in its sheet is lost. */
    private fun plansKept() {
        val schedule = store.schedule
        val morning = ChatPlan("morning", "Утренняя сводка", "Собери утреннюю сводку", days = emptySet())
        val night = ChatPlan("night", "Разбор дня", "Разбери день", time = java.time.LocalTime.of(22, 30))
        schedule.put(morning)
        schedule.put(night)
        val runs = listOf(ChatSchedule.Run(now, now, now + 60_000, ChatSchedule.Run.How.Done, WORK, "Готово."))
        schedule.keepForCheck(schedule.kept + ("night" to ChatSchedule.Kept(now, runs = runs)))
        val file = File(context.filesDir, "arch/root/.config/omalauncher/schedule/night.json")
        settle { file.isFile }
        val text = file.readText()
        file.writeText(text.replace("22:30", "25:30"))
        schedule.load()
        settle { schedule.wrong.size == 1 }
        assertEquals("night", schedule.wrong.single().name)
        assertEquals(listOf("morning"), schedule.plans.map { it.name })
        shot("116-plans-wrong") { Box(Modifier.fillMaxSize().background(Palette.background)) { PlanList(store) {} } }
        file.writeText(text)
        schedule.load()
        settle { schedule.wrong.isEmpty() }
        assertEquals(runs, schedule.kept.getValue("night").runs)

        val new = dev.omalauncher.ui.chat.newPlan("")
        shot("117-plan-days") { Over { PlanSheet(store, new.copy(repeat = ChatPlan.Repeat.Once)) {} } }
        assertNull(schedule.unsaved(null))
        val left = new.copy(message = "Напомни поздравить маму", title = "", repeat = ChatPlan.Repeat.Once, date = java.time.LocalDate.now().plusDays(24), time = java.time.LocalTime.of(10, 15))
        schedule.keepUnsaved(null, left)
        assertEquals(left, schedule.unsaved(null))
        shot("118-plan-unsaved", OTHER_DAY) { Over { PlanSheet(store, dev.omalauncher.ui.chat.newPlan("")) {} } }
        assertEquals(left.message, schedule.unsaved(null)?.message)
        assertEquals(left.date, schedule.unsaved(null)?.date)
        // One with words it was given, or there already, has nothing of that.
        shot("117-plan-there") { Over { PlanSheet(store, morning) {} } }
        assertNull(schedule.unsaved("morning"))
        schedule.keepUnsaved("morning", morning.copy(message = "Другое"))
        schedule.remove(morning)
        assertNull(schedule.unsaved("morning"))
    }

    private fun listedBig() {
        org.robolectric.RuntimeEnvironment.setQualifiers("+w320dp-h700dp")
        context.getSharedPreferences("chat", Context.MODE_PRIVATE).edit().putString("draft:", "Придумай имя для нового виджета").commit()
        anew(5)
        store.search("виджет")
        settle { store.found("виджет") }
        shot("119-big-found") { Listed("виджет") }
    }

    private fun times() {
        val zone = java.time.ZoneId.of("Asia/Tashkent")
        // A Thursday.
        val from = java.time.ZonedDateTime.of(2026, 12, 3, 10, 0, 0, 0, zone)

        fun next(json: String) = ChatPlan.parse("t", json).next(from)?.toLocalDateTime().toString()
        assertEquals("2026-12-04T09:00", next("""{"message":"m","time":"9:00"}"""))
        assertEquals("2026-12-03T11:30", next("""{"message":"m","time":"11:30","days":"daily"}"""))
        assertEquals("2026-12-07T09:00", next("""{"message":"m","time":"09:00","days":["mon","thu"]}"""))
        assertEquals("2026-12-03T12:00", next("""{"message":"m","every_hours":3}"""))
        assertEquals("2026-12-05T08:15", next("""{"message":"m","date":"2026-12-05","time":"08:15"}"""))
        assertEquals("null", next("""{"message":"m","date":"2026-12-01","time":"08:15"}"""))
        for (wrong in listOf("{}", """{"message":"m"}""", """{"message":"m","time":"25:00"}""", """{"message":"m","time":"09:00","days":["xx"]}""", """{"message":"m","every_hours":0}""")) assertTrue(wrong, runCatching { ChatPlan.parse("t", wrong) }.isFailure)
        val plan = ChatPlan.parse("t", """{"message":"m","time":"09:00","days":["mon","thu"],"quiet":true,"model":"haiku"}""")
        assertEquals(plan, ChatPlan.parse("t", plan.toJson().toString()))
        val bound = ChatPlan.parse("t", """{"message":"m","time":"09:05","chat":"$WORK"}""")
        assertEquals(WORK, bound.chat)
        assertEquals(bound, ChatPlan.parse("t", bound.toJson().toString()))
        assertTrue(runCatching { ChatPlan.parse("t", """{"message":"m","time":"09:05","chat":"../x"}""") }.isFailure)
    }

    private fun plans() {
        shot("26-plans-empty") { Box(Modifier.fillMaxSize().background(Palette.background)) { PlanList(store) {} } }
        val morning = ChatPlan("morning", "Утренняя сводка", "Собери утреннюю сводку: погода, календарь на сегодня и заряд телефона", days = emptySet())
        store.schedule.put(morning)
        store.schedule.put(ChatPlan("updates", "Обновления Linux", "Проверь обновления", days = setOf(java.time.DayOfWeek.SUNDAY), on = false))
        store.schedule.put(ChatPlan("builds", "Новые сборки лаунчера", "Проверь сборки", repeat = ChatPlan.Repeat.Hours))
        store.schedule.began(morning, id(2))
        store.schedule.began(morning, WORK)
        shot("27-plans") { Box(Modifier.fillMaxSize().background(Palette.background)) { PlanList(store) {} } }
        shot("28-plan") { Over { PlanSheet(store, morning) {} } }
        val schedule = store.schedule
        val how = ChatSchedule.Run.How.entries
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val answers = listOf("Сегодня +4 и дождь, в календаре две встречи: в 11:00 и в 16:30. Заряд 82 %.", "Claude не отвечает: нет сети. Проверь интернет и запусти ещё раз.")
        val past = listOf(how[1], how[3], how[1], how[5], how[6], how[7]).mapIndexed { i, h -> ChatSchedule.Run(now - i * day, now - i * day + if (i == 2) 9 * 60_000L else 2_000L, now - i * day + 11 * 60_000L, h, WORK, if (i < 3) answers[i % 2] else "") }
        val kept = schedule.kept
        schedule.keepForCheck(kept + (morning.name to kept.getValue(morning.name).copy(runs = past)) + ("builds" to ChatSchedule.Kept(now, runs = past.drop(1))))
        shot("96-plans-ran") { Box(Modifier.fillMaxSize().background(Palette.background)) { PlanList(store) {} } }
        shot("97-plan-view") { Over { PlanView(store, morning, {}) {} } }
        // What's kept is read back as it was, and one that was at work went with the launcher.
        for (run in past) assertEquals(run, ChatSchedule.Run.of(run.toJson()))
        assertEquals(ChatSchedule.Run.How.Cut, ChatSchedule.Run.of(past[0].copy(how = ChatSchedule.Run.How.Working).toJson()).how)
        assertEquals(0L, past[0].late)
        assertEquals(9 * 60_000L, past[2].late)
        schedule.keepForCheck(kept + (morning.name to kept.getValue(morning.name).copy(runs = listOf(ChatSchedule.Run(now, now)))))
        schedule.ended(ChatSchedule.RunOf(morning.name, now), ChatSchedule.Run.How.Quiet, "[quiet] Нового нет.", WORK)
        val run = schedule.kept.getValue(morning.name).runs.single()
        assertEquals(listOf(ChatSchedule.Run.How.Quiet, "Нового нет.", WORK), listOf(run.how, run.said, run.chat))
        // What's over stays as it ended.
        schedule.ended(ChatSchedule.RunOf(morning.name, now), ChatSchedule.Run.How.Cut, "", null)
        assertEquals(ChatSchedule.Run.How.Quiet, schedule.kept.getValue(morning.name).runs.single().how)
        shot("29-list-plans") { App() }
        assertTrue(File(context.filesDir, "arch/root/.config/omalauncher/schedule/morning.json").isFile)
    }

    private fun noThoughts() {
        store.thoughts = ChatThoughts.Never
        working()
        shot("30-no-thoughts") { App() }
    }

    /** A sheet goes with the finger. */
    private fun pulled() {
        opened()
        shot("31-pulled", HEADER, pull = 700f) { App() }
    }

    private fun said() {
        val s = working()
        store.sayIn(WORK, "такси 25", hush = true)
        settle { s.queued.any { it.message == "такси 25" } || s.draft.text.toString() == "такси 25" }
        // Claude was at something of the user's, and that's told of.
        assertFalse(s.hush)
        store.sayIn(id(99), "в никуда", hush = true)
    }

    /** The schedule hears of its own message only: not of what Claude was at before it. */
    private fun ranInChat() {
        // Nothing waits in between: the Claude that isn't there to start would end the work.
        val s = working()
        val schedule = store.schedule
        val now = System.currentTimeMillis()
        schedule.keepForCheck(mapOf("night" to ChatSchedule.Kept(now, runs = listOf(ChatSchedule.Run(now, now)))))

        fun run() = schedule.kept.getValue("night").runs.single()
        s.sendWords("Разбери день", ChatSchedule.RunOf("night", now))
        s.read(JSONObject("""{"type":"result","result":"Плитка готова."}"""))
        assertEquals(ChatSchedule.Run.How.Working, run().how)
        s.read(JSONObject().put("type", "user").put("isReplay", true).put("uuid", s.queued.last().uuid))
        s.read(JSONObject("""{"type":"result","result":"День разобран, три заметки."}"""))
        assertEquals(listOf(ChatSchedule.Run.How.Done, "День разобран, три заметки.", WORK), listOf(run().how, run().said, run().chat))
    }

    private fun telegram() {
        val s = working()
        asks(s, "mcp__tg-user__tg_send_confirm", JSONObject("""{"code":"a1b2c3","to":"Али (id 42)","text":"Буду в семь, встретимся у метро.\nЕсли опоздаю, напишу.","files":["/root/Downloads/план.pdf"]}"""), """[{"type":"addRules"}]""")
        val ask = s.asks.single()
        assertEquals("Али (id 42)\nБуду в семь, встретимся у метро.\nЕсли опоздаю, напишу.\n/root/Downloads/план.pdf", ask.detail)
        assertFalse(ask.offersAlways)
        assertTrue(ask.fits())
        shot("32-telegram") { App() }
    }

    private fun telegramLong() {
        val s = working()
        asks(s, "mcp__tg-user__tg_send_confirm", JSONObject().put("code", "a1b2c3").put("to", "Али (id 42)").put("text", "Длинное сообщение, которое видно целиком. ".repeat(30)))
        assertFalse(s.asks.single().fits())
        assertNull(telegramAct("mcp__tg-user__tg_read_chat"))
        assertEquals("новое", telegramAct("mcp__tg-user__tg_новое"))
        shot("33-telegram-long") { App() }
    }

    /** What's said reaches Claude once, or is in the field again: with a program in Claude Code's place that talks as it does. */
    private fun delivered() {
        val log = File(context.filesDir, "claude.log").apply { delete() }
        val claude = File(context.filesDir, "native/libproot.so")
        claude.parentFile!!.mkdirs()
        claude.writeText(CLAUDE.replace("LOG", log.path))
        assertTrue(claude.setExecutable(true))

        fun heard(words: String) = log.isFile && log.readLines().count { "\"user\"" in it && words in it } > 0

        fun said(s: ChatSession) = s.items.filterIsInstance<ChatItem.User>().map { it.text }

        fun say(
            s: ChatSession,
            words: String,
        ) {
            s.draft.edit { replace(0, length, words) }
            s.send()
        }

        fun until(
            what: String,
            done: () -> Boolean,
        ) = runCatching { settle(done) }.getOrElse { throw AssertionError("$what: ${log.takeIf { it.isFile }?.readText()}") }
        try {
            val s = opened()
            // Stopped, Claude would begin with what waits.
            say(s, "work on")
            until("at work") { heard("work on") && s.unheardWords == null && s.busy }
            say(s, "then this")
            say(s, "and that")
            assertEquals("", s.draft.text.toString())
            until("queued") { heard("and that") }
            s.files += "/root/a.txt"
            s.draft.edit { append("besides") }
            s.stop()
            until("stopped") { !s.busy && s.queued.isEmpty() }
            assertEquals("then this\n\nand that\n\nbesides", s.draft.text.toString())
            repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
            assertFalse("then this" in said(s) || s.busy)
            s.files.clear()

            // Not every model has each mode.
            val mode = s.mode
            s.chooseMode(dev.omalauncher.chat.ChatMode.Auto)
            until("refused") { s.mode == mode }
            s.chooseMode(dev.omalauncher.chat.ChatMode.Plan)
            until("chosen") { log.readText().contains("\"plan\"") }
            assertEquals(dev.omalauncher.chat.ChatMode.Plan, s.mode)

            // Stopped before it was read, it's as if it hadn't been said.
            val was = s.items.size
            say(s, "keep silent")
            assertEquals(was + 1, s.items.size)
            until("sent") { heard("keep silent") }
            assertEquals("keep silent", s.unheardWords)
            s.stop()
            assertEquals(listOf("keep silent", was, false), listOf(s.draft.text.toString(), s.items.size, s.busy))

            // Killed before it was read, the same is said again, not "go on".
            say(s, "die once")
            until("said again") { !s.busy && s.items.lastOrNull().let { it is ChatItem.Reply && "die once" in it.text } }
            assertEquals(1, said(s).count { it == "die once" })
            assertFalse(context.getString(R.string.chat_continue_message) in said(s))
            assertEquals("", s.draft.text.toString())

            // The second time it's the user who says when, with a word about where the message is.
            say(s, "die again")
            until("back") { !s.busy && s.draft.text.toString() == "die again" }
            val note = s.items.last() as ChatItem.Note
            assertTrue(note.canContinue && context.getString(R.string.chat_unheard) in note.text)
            assertFalse("die again" in said(s))
            shot("130-unheard") { App() }
            s.draft.edit { append("\n\nunfinished") }
            s.goOn()
            until("gone on") { !s.busy && (s.items.lastOrNull() as? ChatItem.Reply)?.text?.contains("die again") == true }
            assertEquals("unfinished", s.draft.text.toString())
            s.draft.edit { replace(0, length, "") }

            // No connection: said in words, and what came of the answer stays.
            say(s, "no net")
            until("trying") { s.retry == R.string.chat_retrying_net }
            assertEquals(null, s.unheardWords)
            shot("131-retrying") { App() }
            File(log.path + ".go").writeText("")
            until("given up") { !s.busy }
            assertEquals(context.getString(R.string.chat_trouble_net), (s.items.last() as ChatItem.Note).text)
            assertTrue((s.items.last() as ChatItem.Note).canContinue)
            shot("132-no-net") { App() }
            s.end()

            // It broke off in the middle: what had come stays to be read, and isn't there twice once it's said again.
            fun go(n: Int) = File(log.path + ".go$n").writeText("")
            say(s, "break off")
            until("thought lost") { s.retrying }
            assertTrue("nothing is thought over meanwhile", s.items.last() is ChatItem.User)
            shot("170-broke-off-thinking") { App() }
            go(1)
            until("half of it") { s.retrying && (s.items.last() as? ChatItem.Reply)?.text == "Half of the" }
            shot("171-broke-off-words") { App() }
            go(2)
            until("whole") { !s.busy }
            assertEquals("Half of the answer, and the rest", (s.items.last() as ChatItem.Reply).text)
            assertEquals(1, s.items.takeLastWhile { it !is ChatItem.User }.size)
            say(s, "break off whole")
            until("said at once") { !s.busy && (s.items.last() as? ChatItem.Reply)?.text == "All at once" }
            assertEquals(1, s.items.takeLastWhile { it !is ChatItem.User }.size)
            s.end()

            // A new chat's first words, with nothing of it written down yet.
            store.openNew()
            val n = store.current!!
            say(n, "keep silent, new one")
            until("sent") { heard("new one") }
            assertTrue(n.beginning)
            val after = ChatStore(context, Proot(context, launcherBinds(context)))
            // Another chat looked at first doesn't cost them.
            after.refresh()
            settle { after.saved.isNotEmpty() }
            after.openSaved(after.saved.first { it.id == id(2) })
            after.openNew()
            assertEquals("keep silent, new one", after.current!!.draft.text.toString())
            store.openNew()
            assertEquals("", store.current!!.draft.text.toString())
            n.stop()
            assertTrue(n.unused && n.title.isEmpty())
            assertEquals("keep silent, new one", n.draft.text.toString())
            // One that was said in a chat before the launcher was closed.
            val o = opened()
            say(o, "keep silent here")
            until("sent") { heard("silent here") }
            val later = ChatStore(context, Proot(context, launcherBinds(context)))
            later.refresh()
            settle { later.saved.isNotEmpty() }
            later.openSaved(later.saved.first { it.id == WORK })
            assertEquals("keep silent here", later.current!!.draft.text.toString())
            o.stop()

            // What was being written is there again after a message is changed.
            o.draft.edit { replace(0, length, "unfinished") }
            settle { !o.loading }
            o.edit(o.items.first { it is ChatItem.User } as ChatItem.User)
            assertFalse("unfinished" in o.draft.text)
            assertEquals("unfinished", o.unsaid.first)
            o.stopEditing()
            assertEquals("unfinished", o.draft.text.toString())

            // A message waits for its files.
            o.attach(listOf(android.net.Uri.fromFile(File(context.filesDir, "nothing.pdf"))))
            assertEquals(1, o.copying.size)
            o.send()
            assertEquals("unfinished", o.draft.text.toString())
            o.files += "/root/Downloads/chat/1796318590829-Отчёт.pdf"
            until("not copied") { o.copying.isEmpty() }
            o.copying.add("a big one")
            shot("133-attaching") { App() }
            o.copying.clear()
            assertEquals(1, o.files.size)
            o.end()
        } finally {
            store.open.toList().forEach { it.end() }
            claude.delete()
        }
        for ((words, trouble) in listOf(
            "API Error: 529 Overloaded. This is a server-side issue, usually temporary" to "Busy",
            "API Error: 500 Internal server error" to "Busy",
            "API Error: Can't reach the API server — check your internet or DNS (ENOTFOUND)" to "Net",
            "API Error: Connection lost mid-response. The response above may be incomplete." to "Lost",
            "Failed to authenticate. API Error: 401 OAuth token has expired" to "Login",
            "Not logged in · Please run /login" to "Login",
            "Prompt is too long · the request is ~210000 tokens" to "Full",
            "API Error: Request rejected (429) · Something" to null,
            "Failed to authenticate. API Error: 403 Request not allowed" to null,
            "Your plan has a connection" to null,
        )) assertEquals(words, trouble, dev.omalauncher.chat.ChatTrouble.of(words)?.name)
    }

    /** With no connection: what's said waits for one, and what broke off goes on with it if the user says so. */
    private fun offline() {
        val log = File(context.filesDir, "claude.log").apply { delete() }
        val claude = File(context.filesDir, "native/libproot.so")
        claude.parentFile!!.mkdirs()
        claude.writeText(CLAUDE.replace("LOG", log.path))
        assertTrue(claude.setExecutable(true))
        File(log.path + ".go").writeText("")
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()

        fun heard(words: String) = if (log.isFile) log.readLines().count { "\"user\"" in it && words in it } else 0

        fun said(s: ChatSession) = s.items.filterIsInstance<ChatItem.User>().map { it.text }

        fun say(
            s: ChatSession,
            words: String,
        ) {
            s.draft.edit { replace(0, length, words) }
            s.send()
        }

        fun until(
            what: String,
            done: () -> Boolean,
        ) = runCatching { settle(done) }.getOrElse { throw AssertionError("$what: ${store.net.waits} ${log.takeIf { it.isFile }?.readText()}") }
        val go = context.getString(R.string.chat_continue_message)
        var up = false
        val net = store.net
        net.reach = { up }
        net.begin()
        try {
            val s = opened()
            net.lost()
            say(s, "Проверь плитку на узком экране")
            assertFalse(s.busy || s.running)
            assertEquals(listOf("", 1, setOf(WORK)), listOf(s.draft.text.toString(), s.held.size, net.waits.keys))
            shot("160-held") { App() }
            say(s, "И сохрани снимок")
            assertEquals(1, s.items.count { it is ChatItem.Note })
            store.openNew()
            val n = store.current!!
            say(n, "Собери список покупок")
            assertEquals(2, net.waits.size)
            store.show(null)
            assertTrue(n in store.open)
            shot("161-list-held") { App() }

            // The launcher begins anew meanwhile.
            val after = ChatStore(context, Proot(context, launcherBinds(context)))
            after.net.reach = { false }
            after.net.lost()
            after.net.begin()
            after.refresh()
            settle { after.saved.isNotEmpty() }
            val fresh = after.open.single()
            assertEquals(listOf("Собери список покупок"), said(fresh))
            assertEquals("", after.openNew().draft.text.toString())
            after.openSaved(after.saved.first { it.id == WORK })
            val again = after.current!!
            settle { again.items.size > 4 }
            assertEquals(listOf("Проверь плитку на узком экране", "И сохрани снимок"), said(again).takeLast(2))
            assertEquals(2, again.held.size)
            assertEquals("", again.draft.text.toString())

            // Thought better of, it's in the field.
            store.show(n)
            n.stopWaiting()
            assertEquals(listOf("Собери список покупок", "", true, setOf(WORK)), listOf(n.draft.text.toString(), n.title, n.items.isEmpty(), net.waits.keys))
            n.draft.edit { replace(0, length, "") }

            // A network with no way to Claude is none.
            store.show(s)
            net.found()
            until("blocked") { net.blocked }
            assertEquals(0, heard("Проверь плитку"))
            shot("162-held-blocked") { App() }
            up = true
            net.found()
            until("said") { !s.busy && heard("сохрани снимок") == 1 && (s.items.lastOrNull() as? ChatItem.Reply)?.text?.contains("снимок") == true }
            assertEquals(1, heard("Проверь плитку"))
            // In the order they were said in.
            assertTrue(log.readText().let { it.indexOf("Проверь плитку") < it.indexOf("сохрани снимок") })
            assertEquals(1, said(s).count { it == "Проверь плитку на узком экране" })
            assertTrue(net.waits.isEmpty() && s.held.isEmpty() && s.items.none { it is ChatItem.Note })

            // Claude gave up, and the user wants to say themselves that it goes on.
            store.goesOnByNet = false
            say(s, "no net")
            until("given up") { !s.busy }
            assertTrue(net.waits.isEmpty())
            shot("163-net-gone") { App() }
            net.lost()
            shot("164-net-offline") { App() }
            up = false
            s.goOnLater()
            assertEquals(setOf(WORK), net.waits.keys)
            shot("165-net-planned") { App() }
            Palette.apply(LIGHT)
            shot("165-net-planned-light") { App() }
            Palette.apply(DARK)
            store.show(null)
            shot("166-list-planned") { App() }
            store.show(s)
            s.stopWaiting()
            assertTrue(net.waits.isEmpty())
            s.goOnLater()
            up = true
            net.found()
            until("gone on") { !s.busy && heard(go) == 1 && s.items.lastOrNull() is ChatItem.Reply }
            assertTrue(net.waits.isEmpty())

            // Gone again before it got anywhere, it's waited for without a word.
            store.shown = false
            net.lost()
            say(s, "no net again")
            // It doesn't break off before the connection is gone, or it would go on at once.
            val go2 = File(log.path + ".go").apply { delete() }
            net.found()
            until("on its way") { s.busy }
            up = false
            go2.writeText("")
            until("waits again") { !s.busy && WORK in net.waits }
            assertEquals(ChatNet.TRIES - 1, net.waits.getValue(WORK).tries)
            assertEquals(0, nm.activeNotifications.size)
            // Something else is said: that's to go on with.
            net.lost()
            net.found()
            s.sendWords("Другое")
            assertTrue(net.waits.isEmpty())
            until("other") { !s.busy && heard("Другое") == 1 }
            assertEquals(1, heard(go))

            // Otherwise it goes on by itself, as after the launcher's update, and says nothing of it meanwhile.
            store.goesOnByNet = true
            // The answer before was told of.
            settle { nm.activeNotifications.isNotEmpty() }
            nm.cancelAll()
            File(log.path + ".go").delete()
            say(s, "no net, by itself")
            until("trying") { s.retrying }
            net.lost()
            up = false
            File(log.path + ".go").writeText("")
            until("waits by itself") { !s.busy && WORK in net.waits }
            assertEquals(emptyList<String>(), nm.activeNotifications.map { it.notification.extras.toString() })
            up = true
            net.found()
            until("went on by itself") { !s.busy && heard(go) == 2 && net.waits.isEmpty() }
            // With a network there and no way to Claude, the user is told: it may take them to make one.
            settle { nm.activeNotifications.isNotEmpty() }
            nm.cancelAll()
            up = false
            say(s, "no net, and no way")
            until("waits for a way") { !s.busy && WORK in net.waits }
            settle { nm.activeNotifications.isNotEmpty() }
            s.stopWaiting()
            assertTrue(net.waits.isEmpty())
        } finally {
            store.open.toList().forEach { it.end() }
            nm.cancelAll()
            store.shown = true
            claude.delete()
        }
    }

    /** A new phone: the first screens, and the chat while Linux is on its way. */
    private fun first() {
        shadowOf(context.getSystemService(android.app.role.RoleManager::class.java)).addAvailableRole(android.app.role.RoleManager.ROLE_HOME)
        val files = Look(context) { File(context.filesDir, "look/$it") }

        class Run(
            again: Boolean = false,
            there: Set<ChatWho> = emptySet(),
        ) : FirstRun(again = again, there = there) {
            var put = 0
            var over = false

            override fun tint(look: Looks) {
                if (look == Looks.Ours) Palette.apply(files.colors()!!)
            }

            override fun chosen() {
                put++
            }

            override fun finish() {
                over = true
            }
        }
        val installed = ArrayList<Set<ChatWho>>()
        var linux by mutableStateOf<LinuxState>(LinuxState.NotInstalled)
        val run = Run()
        LiveScreen(context, out).use { screen ->
            screen.show { FirstRunScreen(run, linux) { installed += it } }
            screen.picture("226-first-hello")
            screen.press("Начать")
            screen.picture("227-first-look")
            screen.press("Дальше")
            screen.shows("Есть бесплатные модели, входить не нужно")
            assertEquals(setOf(ChatWho.OpenCode), run.picked)
            screen.press("Codex")
            screen.picture("228-first-chat")
            assertEquals(emptyList<String>(), screen.nameless())
            screen.press("Установить")
            assertEquals(listOf(setOf(ChatWho.OpenCode, ChatWho.Codex)), installed.toList())
            linux = LinuxState.Installing(Stage.Download, "", 0.4f, emptyList())
            screen.pass()
            screen.picture("229-first-home")
            assertEquals("nothing is done on the way", 0, run.put)
            // Back there's nothing more to install, and on again.
            screen.back()
            screen.press("Дальше")
            assertEquals(1, installed.size)
            screen.press("Позже")
            screen.shows("Проведи вверх")
            screen.picture("230-first-done")
            screen.back()
            assertEquals(Step.Done, run.step)
            assertEquals(1, run.put)
            screen.press("На главный экран")
            assertTrue(run.over)
        }
        // Home begun anew from the settings: nothing is done till the last screen, and it can be left.
        org.robolectric.RuntimeEnvironment.setQualifiers("+notnight")
        Palette.apply(LIGHT)
        val again = Run(again = true, there = setOf(ChatWho.Claude))
        LiveScreen(context, out).use { screen ->
            screen.show { FirstRunScreen(again, LinuxState.Installed) { installed += it } }
            screen.shows("Отмена")
            screen.press("Начать")
            screen.picture("231-first-again")
            screen.press("Omarchy")
            settle { screen.pass(); again.look == Looks.Omarchy }
            screen.pass(20)
            screen.picture("231-first-again-omarchy")
            screen.press("Дальше")
            screen.shows("Уже установлен")
            screen.picture("232-first-again-chat")
            screen.back()
            screen.back()
            assertEquals(0, again.put)
            screen.press("Отмена")
            assertTrue(again.over)
            assertEquals(1, installed.size)
        }
        org.robolectric.RuntimeEnvironment.setQualifiers("+night")
        Palette.apply(DARK)
        // The look's files, and its pages before those there are; what was there is kept, and it's placed once.
        val layout = File(context.filesDir, "look/.config/omalauncher/home/layout.toml").apply { parentFile!!.mkdirs() }
        val stock = "# Home\nversion = 1\ncolumns = 5\n\n[[page]]\ntiles = [\n  { widget = \"10-today.owl\", x = 0, y = 0, w = 4, h = 2 },\n]\n\n[cover]\nx = 1\n"
        layout.writeText(stock)
        val drawer = File(context.filesDir, "look/.config/omalauncher/widgets/drawer.owl").apply { parentFile!!.mkdirs() }
        drawer.writeText("mine")
        val told = ArrayList<String>()
        kotlinx.coroutines.runBlocking {
            files.put(chats = false, found = { told += "themes" + File(context.filesDir, "look/.config/omarchy/themes/ristretto/colors.toml").exists() }) {
                told += "widgets" + (drawer.readText() != "mine")
                // As the launcher does with new ones.
                layout.writeText(stock.replace("h = 2 },\n", "h = 2 },\n  { widget = \"07-comic-header.owl\", x = 0, y = 2, w = 4, h = 3 },\n"))
            }
        }
        assertEquals(listOf("themestrue", "widgetstrue"), told)
        val placed = layout.readText()
        assertTrue(placed, placed.startsWith("# Home\nversion = 1\ncolumns = 4\n\n[[page]]\ntiles = [\n  { widget = \"07-comic-header.owl\", x = 0, y = 0, w = 4, h = 3 },"))
        assertTrue(placed, placed.endsWith("]\n\n[[page]]\ntiles = [\n  { widget = \"10-today.owl\", x = 0, y = 0, w = 4, h = 2 },\n]\n\n[cover]\nx = 1\n"))
        assertEquals(1, Regex("07-comic-header").findAll(placed).count())
        assertFalse("40-claude-history" in placed || File(drawer.parentFile, "40-claude-history.owl").exists())
        assertTrue("40-claude-history" in Look.placed(stock, chats = true))
        kotlinx.coroutines.runBlocking { files.put(chats = true, found = {}) {} }
        assertEquals("its place is the user's since", placed, layout.readText())

        // The chat before there's anyone in it.
        shim.delete()
        store.refresh()
        settle { !store.hasClaude }
        store.openNew()
        linux = LinuxState.Installing(Stage.Packages, "", 0.5f, emptyList())
        LiveScreen(context, out).use { screen ->
            screen.show { ChatScreen(store, onEdit = {}, onFolder = {}, onLogin = {}, onExit = {}, linux = linux) }
            screen.shows("Чат устанавливается")
            screen.picture("233-chat-linux")
            linux = LinuxState.Failed(Stage.Packages, "Нет связи", emptyList())
            screen.pass()
            screen.shows("Linux не установился")
            // There, and with no account.
            File(context.filesDir, "arch/root/.claude/.credentials.json").delete()
            shim.parentFile!!.mkdirs()
            java.nio.file.Files.createSymbolicLink(shim.toPath(), File("/root/.local/bin/mise").toPath())
            linux = LinuxState.Installed
            settle { screen.pass(2); store.hasClaude && !store.signed }
            screen.shows("Чтобы Claude отвечал, войди в свой аккаунт Claude. Нужна платная подписка.")
            screen.picture("234-chat-sign-in")
        }
    }

    /** Light, dark or as the phone is, of a theme that has both. */
    private fun mode() {
        val both = { name: String -> name.takeIf { it in setOf("a", "a-light", "b") } }
        assertEquals("a", LightPair.shown("a", LightPair.SYSTEM, both))
        assertEquals("a-light", LightPair.shown("a", LightPair.LIGHT, both))
        assertEquals("b", LightPair.shown("b", LightPair.LIGHT, both))
        org.robolectric.RuntimeEnvironment.setQualifiers("+notnight")
        assertEquals("a-light", LightPair.shown("a", LightPair.SYSTEM, both))
        assertEquals("a", LightPair.shown("a", LightPair.DARK, both))
        org.robolectric.RuntimeEnvironment.setQualifiers("+night")
        assertEquals(listOf("a", "a", "b", "c-light"), listOf("a", "a-light", "b", "c-light").map { LightPair.of(it, setOf("a", "a-light", "b", "c-light")) })
        assertTrue(LightPair.has("a-light", setOf("a", "a-light")) && !LightPair.has("b", setOf("a", "a-light", "b")))
        val read = StyleFile.decode(mapOf("mode" to "dark"))
        assertEquals(LightPair.DARK, read.style[Style.MODE])
        assertEquals(1, StyleFile.decode(mapOf("mode" to "dusk")).problems.size)
        var mode by mutableStateOf(LightPair.SYSTEM)
        LiveScreen(context, out).use { screen ->
            screen.show { Box(Modifier.fillMaxSize().background(Palette.background).padding(24.dp, 80.dp)) { ModeOption(mode) { mode = it } } }
            screen.picture("240-mode")
            screen.press("тёмный")
            assertEquals(LightPair.DARK, mode)
            screen.press("авто")
            screen.shows("как в телефоне")
            assertEquals(LightPair.SYSTEM, mode)
        }
    }

    /** Home as on a new phone, the one before it back, and what's broken off on the way. */
    private fun homeBefore() {
        val root = File(context.filesDir, "reset").apply { deleteRecursively() }

        fun file(name: String) = File(root, name)

        fun write(
            name: String,
            text: String,
        ) = file(name).apply { parentFile!!.mkdirs() }.writeText(text)
        write("widgets/30-mine.owl", "mine")
        write("widgets/10-today.owl", "mine, too")
        write("widgets/.stock-drawer.owl", "stock")
        write("widgets/data/kept.json", "{}")
        write("widget-state/30-mine.owl.json", "what it keeps")
        write("widget-state/30-mine.owl.secret", "secret")
        write("style/style.toml", "theme = \"ristretto\"\n")
        write("home/layout.toml", "my layout")
        var android = "[1]"
        val dropped = ArrayList<String>()
        var breaks = false
        val launcher =
            object : HomeBefore.Launcher {
                override suspend fun shows(names: Set<String>) {
                    assertEquals(names, file("widgets").list()!!.filter { it.endsWith(".owl") && !it.startsWith(".") }.toSet())
                    if (names.isEmpty()) file("widget-state").deleteRecursively()
                    check(!breaks || names.isEmpty()) { "broken off" }
                    // As the launcher writes it while widgets come and go.
                    write("home/layout.toml", "places of ${names.sorted()}")
                }

                override fun stock() {
                    write("widgets/10-today.owl", "stock")
                    write("widgets/drawer.owl", "stock")
                }

                override fun takeAndroid() = android.also { android = "[]" }

                override fun putAndroid(saved: String) {
                    android = saved
                }

                override fun dropAndroid(saved: String) {
                    dropped += saved
                }
            }

        fun mine() {
            assertEquals("mine", file("widgets/30-mine.owl").readText())
            assertEquals("mine, too", file("widgets/10-today.owl").readText())
            assertFalse(file("widgets/drawer.owl").exists())
            assertEquals("what it keeps", file("widget-state/30-mine.owl.json").readText())
            assertEquals("secret", file("widget-state/30-mine.owl.secret").readText())
            assertEquals("theme = \"ristretto\"\n", file("style/style.toml").readText())
            assertEquals("my layout", file("home/layout.toml").readText())
            assertEquals("[1]", android)
        }

        fun new() {
            assertEquals(setOf("10-today.owl", "drawer.owl", ".stock-drawer.owl", "data"), file("widgets").list()!!.toSet())
            assertEquals("stock", file("widgets/10-today.owl").readText())
            assertFalse("ristretto" in file("style/style.toml").readText())
            assertEquals("[]", android)
        }
        val home = HomeBefore(root, launcher, readMs = 1)
        assertNull(home.since)
        kotlinx.coroutines.runBlocking { home.reset() }
        new()
        assertTrue("10-today.owl" in file("home/layout.toml").readText() && "my" !in file("home/layout.toml").readText())
        assertTrue(home.since != null && !home.busy)
        kotlinx.coroutines.runBlocking { home.back() }
        mine()
        // The other one is kept since, so going back is never a loss either.
        kotlinx.coroutines.runBlocking { home.back() }
        new()
        // Broken off half way, the next one goes on from what's kept.
        breaks = true
        runCatching { kotlinx.coroutines.runBlocking { home.back() } }
        assertFalse(home.busy)
        breaks = false
        val later = HomeBefore(root, launcher, readMs = 1)
        assertTrue(later.since != null)
        kotlinx.coroutines.runBlocking { later.back() }
        mine()
        assertEquals(emptyList<String>(), dropped)
        kotlinx.coroutines.runBlocking { later.reset() }
        assertEquals("the one kept before is gone for good", listOf("[]"), dropped)
        new()
    }

    private fun firstBig() {
        shadowOf(context.getSystemService(android.app.role.RoleManager::class.java)).addAvailableRole(android.app.role.RoleManager.ROLE_HOME)
        org.robolectric.RuntimeEnvironment.setQualifiers("+w320dp-h700dp")
        org.robolectric.RuntimeEnvironment.setFontScale(1.5f)
        for ((i, step) in listOf(Step.Hello, Step.Look, Step.Chat, Step.Home, Step.Done).withIndex()) {
            shot("${235 + i}-first-big-${step.name.lowercase()}") { FirstRunScreen(FirstRun(step).apply { asksHome = true }, LinuxState.Installing(Stage.Packages, "", 0.5f, emptyList())) {} }
        }
    }

    private val shim get() = File(context.filesDir, "arch/root/.local/share/mise/shims/claude")

    /** A theme as the launcher has it. */
    private fun themeOf(name: String) = Regex("(?m)^(\\w+) = \"(.*)\"$").findAll(File("src/main/assets/themes/$name.toml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    /** The screen of tasks: every state there is from chats and the schedule, how it folds, and what's begun and put away there. */
    private fun tasks() {
        val claude = File(context.filesDir, "native/libproot.so")
        val log = File(context.filesDir, "tasks.log").apply { delete() }
        val plans = ArrayList<String>()
        var sheet = false

        @Composable
        fun Tasks() = dev.omalauncher.ui.chat.TasksScreen(store, onPlan = { plans += it.name }, onSheet = { sheet = it })

        fun jobs(what: dev.omalauncher.chat.ChatJob.What) = store.tasks.jobs().filter { it.what == what }

        fun seen(done: () -> Boolean) =
            runCatching {
                store.refresh { store.tasks.look() }
                settle { store.tasks.look().let { done() } }
            }.getOrElse { throw AssertionError(store.tasks.jobs().joinToString("\n") { "${it.what} ${it.title}: ${it.about}" }) }

        // Nothing at all.
        File(context.filesDir, "arch/root/.claude/projects").deleteRecursively()
        store.refresh()
        settle { store.saved.isEmpty() }
        Palette.apply(themeOf("claude"))
        shot("300-tasks-none") { Tasks() }

        chats()
        Palette.apply(themeOf("claude"))
        chat(id(6), "Сборка приложения падает", 50) {
            user("Почему падает сборка?", 55)
            say("Нашёл причину: устарел ключ подписи. Исправил и проверил на стенде.", 50)
        }
        chat(id(7), "Перевод статьи о кофе", 95) {
            user("Переведи статью", 100)
            say("Перевёл первую половину.", 96)
        }
        val limited = File(context.filesDir, "arch/root/.claude/projects/-root-claude/${id(7)}.jsonl")
        limited.appendText(JSONObject().put("type", "assistant").put("uuid", "limit").put("sessionId", id(7)).put("cwd", "/root/claude").put("isApiErrorMessage", true).put("timestamp", Instant.ofEpochMilli(now - 95 * 60_000L).toString()).put("message", JSONObject("""{"content":[{"type":"text","text":"You've hit your session limit · resets 3pm"}]}""")).toString() + "\n")
        chat(id(8), "Список покупок", 200) {
            user("Собери список", 210)
            say("Собрал, 12 позиций.", 200)
        }
        // Suggested after its last answer, and one from before it.
        fun last(id: String) = File(context.filesDir, "arch/root/.claude/projects/-root-claude/$id.jsonl").readLines().last { "\"assistant\"" in it }.let { JSONObject(it).getString("uuid") }
        store.keepSuggested(id(6), "Обнови ключ и на рабочей сборке", last(id(6)))
        store.keepSuggested(id(8), "Это уже не к месту", "another")
        val soon = java.time.LocalTime.now().plusHours(2).withSecond(0).withNano(0)
        store.schedule.put(ChatPlan("morning", "Утренняя сводка", "Собери утреннюю сводку: погода, встречи, письма", time = soon))
        store.schedule.put(ChatPlan("night", "Резервная копия", "Сделай копию", time = java.time.LocalTime.of(22, 30), on = false))
        store.schedule.keepForCheck(store.schedule.kept + ("night" to ChatSchedule.Kept(now, runs = listOf(ChatSchedule.Run(now - 9 * 3_600_000L, now - 9 * 3_600_000L, now - 9 * 3_600_000L + 5000, ChatSchedule.Run.How.Failed, null, "Не хватило места на диске")))))
        store.refresh()
        settle { store.saved.size == 8 }
        store.unread = setOf(id(3))
        store.cut = setOf(id(4))
        store.openSaved(store.saved.first { it.id == id(2) })
        val asking = store.current!!
        settle { !asking.loading }
        asking.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(2)}","permissionMode":"auto"}"""))
        stream(asking, """{"type":"message_start"}""")
        asks(asking, "AskUserQuestion", JSONObject("""{"questions":[{"question":"Какую версию оставить: новую или прежнюю?","header":"Версия","options":[{"label":"Новую","description":""},{"label":"Прежнюю","description":""}]}]}"""))
        working()
        store.show(null)
        seen { jobs(dev.omalauncher.chat.ChatJob.What.Limit).size == 1 && jobs(dev.omalauncher.chat.ChatJob.What.Suggested).size == 1 }
        val all = store.tasks.jobs()
        assertEquals(
            listOf("Working ${WORK}", "Question ${id(2)}", "Limit ${id(7)}", "Cut ${id(4)}", "RunFailed null", "Ready ${id(3)}", "Suggested ${id(6)}", "Soon null", "Done ${id(8)}"),
            all.map { "${it.what} ${it.chat}" },
        )
        assertEquals(5, store.tasks.waiting)
        assertEquals(all.size, all.map { it.key }.toSet().size)
        shot("301-tasks") { Tasks() }
        Palette.apply(themeOf("claude-light"))
        shot("302-tasks-light") { Tasks() }
        Palette.apply(DARK)
        shot("303-tasks-own-theme") { Tasks() }
        // In its place, between the title and the tabs, which say how many wait.
        for ((theme, n) in listOf("claude" to 411, "claude-light" to 414)) {
            Palette.apply(themeOf(theme))
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                assertTrue(screen.tells("Задачи, ждут тебя: 5"))
                screen.press("Задачи, ждут")
                assertTrue(screen.has("Важные · 5") && screen.has("Добавь задачу"))
                assertEquals(emptyList<String>(), screen.nameless())
                assertTrue("its field is over the tabs", screen.y("Добавь задачу") + 40 * context.resources.displayMetrics.density < screen.y("Созданное"))
                screen.picture("$n-tab-tasks")
                screen.hold("Длинное название чата")
                screen.picture("${n + 1}-tab-tasks-menu")
                // No drawer from under a sheet.
                screen.drag(0.2f, 0.3f, byX = 0.6f)
                screen.pass()
                assertFalse(screen.has("Недавние"))
                // Let go beside the sheet, that's a touch that closes it.
                if (screen.has("Убрать в решённые")) screen.back()
                // Only what's in sight is there to find: those before it are folded meanwhile.
                screen.press("Важные · 5")
                screen.press("Утренняя сводка")
                assertTrue(screen.has("Собери утреннюю сводку"))
                screen.picture("${n + 2}-tab-tasks-plan")
                screen.back()
                screen.press("Важные · 5")
                screen.press("Лаунчер, близкий к оригиналу")
                assertEquals(id(2), store.current?.id)
                assertFalse(screen.has("Созданное"))
                screen.back()
                assertTrue("back among the tasks", screen.has("Важные · 5"))
            }
        }
        Palette.apply(themeOf("claude"))

        claude.parentFile!!.mkdirs()
        claude.writeText(CLAUDE.replace("LOG", log.path))
        assertTrue(claude.setExecutable(true))
        try {
            LiveScreen(context, out).use { screen ->
                screen.show { Tasks() }
                assertTrue(screen.has("Важные · 5") && screen.has("Требуется ответ"))
                assertFalse(screen.has("Это уже не к месту"))
                // On its way, and folded.
                screen.press("Важные · 5", frames = 4)
                screen.picture("304-tasks-folding")
                screen.pass()
                assertFalse(screen.has("Требуется ответ"))
                screen.press("Решённые · 1")
                assertTrue(screen.has("Список покупок"))
                screen.picture("305-tasks-done")
                // Looked for, it's shown whatever is folded.
                screen.press("Поиск по задачам")
                assertFalse("one field at a time", screen.has("Добавь задачу"))
                screen.type("верси")
                assertTrue(screen.has("Требуется ответ") && !screen.has("Список покупок"))
                screen.picture("306-tasks-search")
                screen.press("Очистить поиск")
                screen.press("Важные · 5")
                // Put away, a failed run is no more news, and a chat is among those done.
                screen.hold("Длинное название чата")
                assertTrue(sheet)
                screen.picture("307-tasks-menu")
                screen.press("Убрать в решённые")
                assertFalse(sheet)
                assertTrue(screen.has("Важные · 4"))
                assertTrue(store.tasks.jobs().any { it.chat == id(4) && it.what == dev.omalauncher.chat.ChatJob.What.Done })
                // A chat of another project.
                screen.press("Все проекты")
                screen.picture("308-tasks-projects")
                screen.press("Домашняя")
                assertTrue(screen.has("Важные · 1") && screen.has("Расходы за ноябрь"))
                screen.press("Домашняя")
                screen.press("Все проекты")
                // A task of the schedule is the caller's to show.
                screen.press("Утренняя сводка")
                assertEquals(listOf("morning"), plans)
                // What was suggested is said in its chat, which stays closed.
                screen.press("Начать: Обнови ключ")
                assertNull(store.current)
                assertTrue(store.tasks.jobs().any { it.chat == id(6) && it.part != dev.omalauncher.chat.ChatJob.Part.Offered })
                screen.picture("309-tasks-started")
                settle { log.isFile && log.readLines().any { "Обнови ключ и на рабочей сборке" in it } }
                // Written there, a new one begins, and the screen stays.
                screen.type("Собери отчёт, work on")
                screen.picture("310-tasks-written")
                screen.press("Начать задачу")
                assertNull(store.current)
                assertEquals("", store.tasks.draft.text.toString())
                settle { log.readLines().any { "Собери отчёт" in it } }
                val new = store.open.first { s -> s.items.any { it is ChatItem.User && "Собери отчёт" in it.text } }
                settle { new.id != null }
                screen.pass()
                assertTrue(screen.has("Собери отчёт"))
                screen.picture("311-tasks-added")
                // Opened, it's in front.
                screen.press("Лаунчер, близкий к оригиналу")
                assertEquals(id(2), store.current?.id)
                store.show(null)
            }
        } finally {
            claude.delete()
            store.open.toList().forEach { it.end() }
        }
        // What was put away is so after the launcher begins anew, until there's something newer.
        assertFalse(dev.omalauncher.chat.ChatTasks(context, store).jobs().any { it.chat == id(4) && it.part == dev.omalauncher.chat.ChatJob.Part.Waiting })
    }

    /** Begun by the launcher's own buttons: what Claude is told of it isn't in the chat, and what wasn't written in it leaves nothing. */
    private fun topics() {
        val widgets = Proot(context, launcherBinds(context)).hostFile("/root/.config/omalauncher/widgets").apply { mkdirs() }
        File(widgets, "weather.owl").writeText("widget \"weather\" { }")
        val spec = WidgetSpec(File(widgets, "weather.owl"), "Погода", 0, 0, null)
        store.openNew().draft.edit { append("Начатое") }
        val begun = store.current!!
        store.beginOn(newOwlCommand("claude", OwlKind.Widget).topic)
        val new = store.current!!
        assertEquals("/root/.config/omalauncher/widgets", new.cwd)
        assertTrue(new.command(), "I want you to create a home-screen widget" in new.command() && "page:" !in new.command())
        shot("215-topic-new") { App() }
        assertTrue(store.openNew() === begun)
        assertTrue("nothing was written in it", new !in store.open)

        val edit = editWidgetCommand("claude", spec)
        assertTrue(edit.line, edit.line.startsWith("cd ~/.config/omalauncher/widgets && claude ") && edit.line.endsWith("Ask me what to change.'; exec bash"))
        store.beginOn(edit.topic)
        val s = store.current!!
        assertEquals(listOf("/root/.config/omalauncher/widgets/weather.owl"), s.files.toList())
        assertTrue(s.command(), "What to change I say in this chat." in s.command() && "Ask me what to change" !in s.command())
        shot("216-topic-edit") { App() }
        s.send()
        assertTrue("a file alone isn't a wish", s.unused && s.files.size == 1)
        store.keepDrafts()
        assertEquals("only what the user wrote", "Начатое", store.drafts[""])
        s.draft.edit { append("Крупнее") }
        store.show(null)
        assertTrue("what was written stays", s in store.open)
        // It's told the same after the launcher was closed.
        s.read(JSONObject().put("type", "system").put("subtype", "init").put("session_id", id(9)))
        assertEquals(edit.topic.about, ChatStore(context, Proot(context, launcherBinds(context))).aboutOf(id(9)))

        // Someone else's widget is only looked at, and that's no choice for other chats.
        val review = reviewSharedWidgetCommand("claude", "/root/shared.owl")
        assertTrue(review.line, " --permission-mode plan " in review.line)
        store.beginOn(review.topic, ChatWho.Claude, null)
        val look = store.current!!
        assertTrue(look.command(), "--permission-mode plan" in look.command() && "--allowedTools Read,Glob,Grep " in look.command())
        look.read(JSONObject().put("type", "system").put("subtype", "init").put("session_id", id(8)))
        assertTrue(store.optionsOf(null).mode != ChatMode.Plan && store.optionsOf(id(8)).mode == ChatMode.Plan)
        assertEquals("Мне прислали виджет. Проверь, можно ли его добавлять.", context.getString(review.topic.words!!, review.topic.name))
        assertTrue("«Погода»" in checkSecretsCommand("claude", spec).topic.let { context.getString(it.words!!, it.name) })
        store.open.clear()

        // A file for the user is there as soon as it's named.
        val file = Proot(context, launcherBinds(context)).hostFile("/sdcard/Download/Текст для друга.txt")
        file.parentFile!!.mkdirs()
        val answers = working()
        file.writeText("Привет")
        File(file.parentFile, "старое.txt").writeText("x")
        File(file.parentFile, "старое.txt").setLastModified(1000)
        file.setLastModified(System.currentTimeMillis() + 60_000)
        for (event in listOf("""{"type":"content_block_start","content_block":{"type":"text","text":""}}""", """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Готово: `/sdcard/Download/Текст для друга.txt`, а `/sdcard/Download/старое.txt` не менял. Дальше расскажу, что в нём написано и как его отправить"}}""")) {
            answers.read(JSONObject().put("type", "stream_event").put("event", JSONObject(event)))
        }
        settle { (answers.items.lastOrNull() as? ChatItem.Reply)?.text?.startsWith("Готово") == true }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            repeat(10) {
                screen.pass()
                Thread.sleep(20)
            }
            screen.picture("218-file-at-once")
        }
        store.open.clear()

        // Without Claude Code there's nobody to answer.
        assertEquals(ChatTrouble.Missing, ChatTrouble.of("bash: line 1: exec: claude: not found"))
        shim.delete()
        store.refresh()
        settle { !store.hasClaude }
        store.openNew()
        shot("217-no-claude") { App() }
    }

    /** Services Claude can reach: what they're like, signing in, turning off for all chats, adding. */
    private fun links() {
        val claude = File(context.filesDir, "arch/root/.claude")
        val settings = File(claude, "settings.json").apply { writeText("""{"theme": "dark", "deniedMcpServers": [{"serverUrl": "https://*.bad.example/*"}]}""") }
        val log = File(claude, "log").apply { delete() }

        fun tools(vararg names: String) = JSONArray(names.map { JSONObject().put("name", it).put("annotations", JSONObject()) })

        fun server(
            status: String,
            url: String,
            vararg tools: String,
        ) = JSONObject().put("status", status).put("source", "claudeai").put("config", JSONObject().put("type", "claudeai-proxy").put("url", url)).put("tools", tools(*tools))
        File(claude, "links.json").writeText(
            JSONObject()
                .put("claude.ai Gmail", server("connected", "https://gmail.example.com/mcp/v1", "search_threads", "get_message", "create_draft", "update_label", "send_message", "trash_thread"))
                .put("claude.ai Google Calendar", server("connected", "https://calendar.example.com/mcp", "list_events", "create_event", "delete_event").put("late", true))
                .put("claude.ai Notion", server("needs-auth", "https://mcp.notion.com/mcp"))
                .put("claude.ai Railway", server("slow", "https://mcp.railway.com", "list-projects", "deploy"))
                .put("claude.ai MacroDroid", server("failed", "https://remote.macrodroid.com/mcp"))
                .put("tg-user", JSONObject().put("status", "connected").put("source", "user").put("config", JSONObject().put("type", "stdio").put("command", "/root/.local/bin/python").put("env", JSONObject().put("KEY", "secret-key"))).put("tools", tools("tg_search", "tg_read_chat", "tg_send_confirm")))
                .toString(),
        )
        val proot = File(context.filesDir, "native/libproot.so")
        proot.parentFile!!.mkdirs()
        proot.writeText("#!/bin/sh\nexec /usr/bin/python3 ${File("src/shots/python/links-fake.py").absolutePath} ${claude.path} \"\$@\"\n")
        assertTrue(proot.setExecutable(true))
        val links = store.links

        fun state(title: String) = links.all.firstOrNull { it.title == title }?.state

        fun times(word: String) = if (log.isFile) log.readLines().count { it.startsWith(word) } else 0

        fun until(
            what: String,
            done: () -> Boolean,
        ) = runCatching { settle(done) }.getOrElse { throw AssertionError("$what: ${links.all.map { it.title to it.state }} looking ${links.looking} silent ${links.silent} ${log.takeIf { it.isFile }?.readText()}") }
        LiveScreen(context, out).use { screen ->
            screen.show { App() }
            screen.press("Меню")
            screen.press("Настройки")
            screen.press("Подключения")
            until("all are known") { screen.pass(1); links.all.size == 6 && !links.looking }
            assertEquals(listOf("Gmail", "Google Calendar", "MacroDroid", "Notion", "Railway", "Telegram"), links.all.map { it.title })
            assertEquals("a slow one was connected anew by itself", ChatLink.State.On, state("Railway"))
            assertEquals(ChatLink.State.Failed, state("MacroDroid"))
            assertEquals("and one that had said nothing of itself", 3, links.all.first { it.title == "Google Calendar" }.does.size)
            assertFalse("keys aren't kept", context.getSharedPreferences("chat", Context.MODE_PRIVATE).all.values.any { "secret-key" in it.toString() })
            screen.pass()
            screen.shows("Смотрит, меняет, отправляет")
            assertEquals("what isn't known isn't harmless", setOf(Does.Look, Does.Edit), links.all.first { it.title == "Railway" }.does)
            screen.picture("192-links")
            assertEquals(emptyList<String>(), screen.nameless())
            // Signing in, by way of the browser.
            screen.press("Notion")
            screen.picture("193-link-login")
            screen.press("Войти")
            var went: Intent? = null
            until("the site is opened") { screen.pass(1); shadowOf(context.applicationContext as Application).nextStartedActivity?.let { went = it }; went != null }
            assertEquals("https://claude.ai/start-auth?claude.ai+Notion", went!!.dataString)
            File(claude, "signed").writeText("")
            links.back()
            until("signed in") { state("Notion") == ChatLink.State.On }
            screen.back()
            // Off for all chats.
            screen.press("Gmail")
            screen.shows("Создаёт, меняет, отправляет, удаляет")
            screen.picture("194-link")
            screen.press("Использовать")
            until("turned off") { screen.pass(1); store.claudeHas.refused() == setOf("claude.ai Gmail") }
            assertEquals(ChatLink.State.Off, state("Gmail"))
            assertEquals("what's there stays", "dark", JSONObject(settings.readText()).getString("theme"))
            assertEquals("https://*.bad.example/*", JSONObject(settings.readText()).getJSONArray("deniedMcpServers").getJSONObject(0).getString("serverUrl"))
            screen.picture("195-link-off")
            // More than the screen holds.
            File(claude, "links.json").let { file -> file.writeText(JSONObject(file.readText()).apply { for (name in listOf("Docs", "Drive", "Sheets", "Slides")) put("claude.ai Google $name", server("connected", "https://$name.example.com/mcp", "read_file", "update_file")) }.put("claude.ai Obsidian", server("connected", "https://notes.example.com/mcp", "search_notes")).toString()) }
            links.lookAgain()
            screen.pass()
            screen.shows("Проверяю…")
            screen.picture("195-links-looking")
            val seen = HashSet<ChatLink.State?>()
            until("looked again") { seen += state("Railway"); !links.looking && links.ready }
            assertEquals("what works isn't in motion each time", setOf<ChatLink.State?>(ChatLink.State.On), seen)
            assertEquals("still there to be turned on", ChatLink.State.Off, state("Gmail"))
            screen.pass()
            screen.press("Использовать")
            until("turned on") { screen.pass(1); state("Gmail") == ChatLink.State.On && !links.looking }
            assertEquals(emptySet<String>(), store.claudeHas.refused())
            screen.back()
            screen.press("MacroDroid")
            screen.picture("196-link-failed")
            screen.back()
            // By address.
            assertEquals(listOf("https://mcp.linear.app/mcp", "http://192.168.1.5:3000/mcp", null, null, null), listOf(" mcp.linear.app/mcp", "http://192.168.1.5:3000/mcp", "http://mcp.linear.app/mcp", "linear", "").map(ChatLink.Companion::addressOf))
            assertEquals(listOf("linear", "linear-2", "notes"), listOf(ChatLink.nameFor("https://mcp.linear.app/mcp", emptyList()), ChatLink.nameFor("https://mcp.linear.app/mcp", listOf("linear")), ChatLink.nameFor("https://api.notes.example.com/sse", emptyList())))
            screen.press("Добавить подключение")
            screen.picture("197-link-add")
            screen.back()
            screen.drag(0.5f, 0.8f, byY = -0.5f)
            screen.pass()
            screen.picture("197-links-scrolled")
            screen.press("Добавить подключение")
            screen.press("По адресу")
            screen.picture("198-link-address")
            screen.back()
            var wrong: String? = "not yet"
            links.add("mcp.linear.app/mcp", "a'key") { wrong = it }
            until("added") { wrong == null && state("Linear") == ChatLink.State.Login && !links.looking }
            assertEquals("""add linear {"type":"http","url":"https://mcp.linear.app/mcp","headers":{"Authorization":"Bearer a'key"}}""", log.readLines().last { it.startsWith("add") }.replace("\\/", "/"))
            screen.pass()
            Palette.apply(LIGHT)
            screen.pass()
            screen.picture("199-links-light")
            Palette.apply(DARK)
            screen.pass()
            screen.press("Linear")
            screen.press("Удалить")
            screen.picture("200-link-remove")
            screen.press("Удалить")
            until("removed") { screen.pass(1); state("Linear") == null && !links.looking }
            screen.back()
            screen.pass()
            settle { !links.ready }
        }
        // A chat that has been begun ends, and its next message finds another Claude, which knows of it.
        store.openSaved(store.saved.first { it.id == WORK })
        val s = store.current!!
        settle { !s.loading }

        fun say(words: String) {
            s.draft.edit { replace(0, length, words) }
            s.send()
            until("$words: ${s.items.lastOrNull()}") { !s.busy && (s.items.lastOrNull() as? ChatItem.Reply)?.text?.endsWith("Done") == true && s.items.filterIsInstance<ChatItem.User>().last().text == words }
        }
        say("one")
        say("two")
        assertEquals("one Claude for both", 1, times("chat"))
        var done = false
        links.turn(links.all.first { it.title == "Telegram" }, false) { done = it }
        settle { done }
        say("three")
        assertEquals("another Claude", 2, times("chat"))
        // Begun by a program: what's written in a new one stays.
        val begun = store.openNew().also { it.draft.edit { append("Начатое") } }
        File(context.filesDir, "arch/root/shop").mkdirs()
        store.beginWith("Разбери задачу", "/root/shop")
        val told = store.current!!
        assertEquals(listOf("/root/shop", "Разбери задачу"), listOf(told.cwd, (told.items.first() as ChatItem.User).text))
        until("it's answered") { !told.busy && (told.items.lastOrNull() as? ChatItem.Reply)?.text?.endsWith("Done") == true }
        assertTrue(begun in store.open && begun.draft.text.toString() == "Начатое")
        store.beginWith("И ещё", "/root/gone")
        assertEquals(store.home(), store.current!!.cwd)
        store.open.toList().forEach { it.end() }
    }

    /** With the bridge as it is (assets/codex-chat.py) and a made-up Codex under it. */
    private fun codex() {
        val root = File(context.filesDir, "arch/root")
        val log = File(context.filesDir, "codex.log").apply { delete() }
        val proot = File(context.filesDir, "native/libproot.so")
        proot.parentFile!!.mkdirs()
        proot.writeText(PROOT_OF_CODEX.replace("@ROOT", root.path).replace("@LOG", log.path).replace("@BRIDGE", File("src/main/assets").absolutePath + "/").replace("@FAKE", File("src/shots/python/codex-fake.py").absolutePath))
        assertTrue(proot.setExecutable(true))
        assertTrue(File("src/shots/python/codex-fake.py").setExecutable(true))

        fun sent(method: String) = if (log.isFile) log.readLines().map(::JSONObject).filter { it.optString("method") == method }.map { it.getJSONObject("params") } else emptyList()

        fun until(
            what: String,
            done: () -> Boolean,
        ) = runCatching { settle(done) }.getOrElse { throw AssertionError("$what: ${store.current?.items?.lastOrNull()} ${log.takeIf { it.isFile }?.readText()?.takeLast(1500)}") }

        fun say(
            s: ChatSession,
            words: String,
        ) {
            s.draft.edit { replace(0, length, words) }
            s.send()
        }

        fun last(s: ChatSession) = (s.items.lastOrNull() as? ChatItem.Reply)?.text
        // Without Codex there's nothing of it to see.
        assertFalse(ChatWho.Codex in store.there)
        File(root, ".codex").mkdirs()
        File(root, ".codex/auth.json").writeText("{}")
        File(root.parentFile, "usr/bin").mkdirs()
        File(root.parentFile, "usr/bin/python3").writeText("")
        store.refresh()
        until("there") { ChatWho.Codex in store.there }
        try {
            store.show(null)
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.hold("Новый чат")
                screen.shows("Codex")
                screen.picture("184-who-new")
                screen.press("Codex")
                screen.shows("Кто отвечает")
                assertEquals(ChatWho.Codex, store.current!!.who)
                screen.press("Claude")
                assertEquals(ChatWho.Claude, store.current!!.who)
                screen.press("Codex")
                until("models") { store.modelsOf(ChatWho.Codex).isNotEmpty() && store.limitsOf(ChatWho.Codex).isNotEmpty() }
                screen.pass()
                screen.picture("185-who-welcome")
                screen.press("GPT-X")
                screen.shows("По умолчанию")
                screen.picture("186-codex-models")
                screen.back()
            }
            val s = store.current!!
            assertEquals(listOf(ChatMode.Ask, ChatMode.Edits, ChatMode.Plan), s.who.modes)
            s.chooseMode(ChatMode.Ask)
            say(s, "hello")
            until("answered") { !s.busy && last(s) == "Answer to hello" }
            assertEquals(ChatWho.Codex, store.whoOf(s.id))
            say(s, "touch")
            until("asks") { s.asks.size == 1 }
            shot("187-codex-asks") { App() }
            s.allow(s.asks.single(), always = false)
            until("touched") { !s.busy && last(s) == "touched accept" }
            say(s, "edit")
            until("asks of a file") { s.asks.size == 1 }
            assertEquals("Edit", s.asks.single().tool)
            s.deny(s.asks.single(), "call it y")
            until("not edited") { !s.busy && last(s)?.endsWith("Answer to The user said no to this, and: call it y") == true }
            s.measure()
            until("measured") { s.context100 == 50 }
            store.goesOnByNet = false
            say(s, "no net")
            until("no net") { !s.busy && (s.items.lastOrNull() as? ChatItem.Note)?.text?.startsWith("Нет связи с Codex") == true }
            say(s, "limit")
            until("out of it") { !s.busy && (s.items.lastOrNull() as? ChatItem.Note)?.let { it.until > 0 } == true }
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.picture("188-codex-limit")
                screen.press("Продолжить в Claude")
                screen.shows("Anthropic")
                screen.back()
                assertFalse(screen.sees("Anthropic"))
            }
            // What's chosen for a chat with Codex isn't for the next with Claude.
            assertEquals(ChatWho.Claude, store.openNew().who)
            store.refresh()
            until("listed") { store.saved.any { it.id == s.id } }
            store.show(null)
            shot("189-codex-list") { App() }

            // A chat with Claude goes on with Codex, which is told all of it, and stays as it was.
            val old = opened()
            val before = store.transcript(WORK)!!.readText()
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.press(store.modelName(null))
                screen.press("Codex")
                screen.shows("OpenAI")
                screen.picture("190-go-on-with")
                screen.press("Продолжить в Codex")
                screen.shows("продолжает Codex")
                screen.picture("191-went-on")
            }
            val on = store.current!!
            assertTrue(on !== old && on.who == ChatWho.Codex && on.title == old.title)
            say(on, "hello")
            until("answered there") { !on.busy && last(on) == "Answer to hello" }
            val told = sent("thread/inject_items").last().toString()
            assertTrue(told, "текст прилипает к краю" in told && "Виджет уже обновился" in told && "owl-check weather.owl" in told)
            assertEquals(before, store.transcript(WORK)!!.readText())
            // Changed by the user, a message goes on from before it.
            val first = on.items.last { it is ChatItem.User } as ChatItem.User
            on.edit(first)
            on.draft.edit { replace(0, length, "hello instead") }
            on.send()
            until("instead") { !on.busy && last(on) == "Answer to hello instead" }
            assertEquals(1, on.items.count { it is ChatItem.User && it.text.startsWith("hello") })

            // Opened again it's as it was, and with Codex.
            val id = on.id!!
            on.end()
            store.show(null)
            store.open.clear()
            store.refresh()
            until("there again") { store.saved.any { it.id == id } }
            store.openSaved(store.saved.first { it.id == id })
            val again = store.current!!
            until("read") { !again.loading && last(again) == "Answer to hello instead" }
            assertEquals(ChatWho.Codex, again.who)
            assertEquals(1, again.items.count { it is ChatItem.User && it.text.startsWith("hello") })
            val deleted = sent("thread/delete").size
            store.delete(store.saved.first { it.id == id })
            until("deleted") { sent("thread/delete").size > deleted }
        } finally {
            store.open.toList().forEach { it.end() }
            proot.delete()
        }
    }

    /** With the bridge as it is (assets/acp-chat.py) and a made-up OpenCode under it. */
    private fun opencode() {
        val root = File(context.filesDir, "arch/root")
        val log = File(context.filesDir, "acp.log").apply { delete() }
        val proot = File(context.filesDir, "native/libproot.so")
        proot.parentFile!!.mkdirs()
        val fake = File("src/shots/python/acp-fake.py")
        proot.writeText(PROOT_OF_CODEX.replace("@ROOT", root.path).replace("@LOG", log.path).replace("@BRIDGE", File("src/main/assets").absolutePath + "/").replace("@FAKE", fake.absolutePath))
        assertTrue(proot.setExecutable(true) && fake.setExecutable(true))

        fun sent(method: String) = if (log.isFile) log.readLines().map(::JSONObject).filter { it.optString("method") == method }.map { it.getJSONObject("params") } else emptyList()

        fun until(
            what: String,
            done: () -> Boolean,
        ) = runCatching { settle(done) }.getOrElse { throw AssertionError("$what: ${store.current?.items?.lastOrNull()} ${log.takeIf { it.isFile }?.readText()?.takeLast(1500)}") }

        fun say(
            s: ChatSession,
            words: String,
        ) {
            s.draft.edit { replace(0, length, words) }
            s.send()
        }

        fun last(s: ChatSession) = (s.items.lastOrNull() as? ChatItem.Reply)?.text?.trim()

        val signs = listOf("root/.local/share/mise/shims/opencode", "usr/bin/python3").map { File(root.parentFile, it) }
        for (one in signs) {
            one.parentFile!!.mkdirs()
            one.writeText("")
        }
        store.refresh()
        until("there") { ChatWho.OpenCode in store.there }
        try {
            store.show(null)
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.hold("Новый чат")
                screen.press("OpenCode")
                assertEquals(ChatWho.OpenCode, store.current!!.who)
                until("models") { store.modelsOf(ChatWho.OpenCode).isNotEmpty() }
                screen.pass()
                // Before anything is said, what becomes of it.
                screen.shows("DeepSeek V4.1 Flash: бесплатная модель. Написанное не хранят")
                screen.picture("219-opencode-welcome")
                screen.press("DeepSeek V4.1 Flash")
                screen.shows("но может учиться на написанном")
                screen.picture("220-opencode-models")
                screen.press("Big Pickle")
                screen.back()
                screen.shows("личного лучше не писать")
                screen.picture("221-opencode-learns")
            }
            val s = store.current!!
            assertEquals("opencode/big-pickle", s.model)
            s.chooseModel(null)
            say(s, "hello")
            until("answered") { !s.busy && last(s) == "You said: hello" }
            assertEquals("opencode/deepseek-v4.1-flash-free", sent("session/set_config_option").first().getString("value"))
            assertEquals(ChatWho.OpenCode, store.whoOf(s.id))
            say(s, "run touch b")
            until("asks") { s.asks.size == 1 }
            shot("222-opencode-asks") { App() }
            s.allow(s.asks.single(), always = false)
            until("ran") { !s.busy && last(s) == "Ran it." }
            say(s, "out")
            until("signed out") { !s.busy && (s.items.lastOrNull() as? ChatItem.Note)?.text?.startsWith("Вход в OpenCode") == true }
            store.goesOnByNet = false
            say(s, "no net")
            until("no net") { !s.busy && (s.items.lastOrNull() as? ChatItem.Note)?.text?.startsWith("Нет связи с OpenCode") == true }
            say(s, "spent")
            until("spent") { !s.busy && (s.items.lastOrNull() as? ChatItem.Note)?.text?.startsWith("Бесплатный лимит OpenCode закончился, обновится") == true }
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.shows("Продолжить в Claude")
                screen.picture("270-free-limit")
            }
            store.refresh()
            until("listed") { store.saved.any { it.id == s.id } }

            // A chat with Claude goes on with it, and it's told all of it.
            val old = opened()
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.press(store.modelName(null))
                screen.press("OpenCode")
                screen.shows("Написанное не хранят")
                screen.picture("223-go-on-with-opencode")
                screen.press("Продолжить в OpenCode")
                screen.shows("продолжает OpenCode")
            }
            val on = store.current!!
            assertTrue(on !== old && on.who == ChatWho.OpenCode)
            say(on, "hello")
            until("answered there") { !on.busy && last(on) == "You said: hello" }
            assertTrue("текст прилипает к краю" in sent("session/prompt").last().toString())
            // Changed by the user, a message goes on from before it.
            on.edit(on.items.last { it is ChatItem.User } as ChatItem.User)
            on.draft.edit { replace(0, length, "hello instead") }
            on.send()
            until("instead") { !on.busy && last(on) == "You said: hello instead" }
            assertEquals(1, on.items.count { it is ChatItem.User && it.text.startsWith("hello") })
            val told = sent("session/prompt").last().toString()
            assertTrue(told, "текст прилипает к краю" in told && "You said: hello" !in told)
            on.end()
            val deleted = sent("session/delete").size
            store.refresh()
            until("there again") { store.saved.any { it.id == on.id } }
            store.delete(store.saved.first { it.id == on.id })
            until("deleted") { sent("session/delete").size > deleted }

            // Where it's the only one, a new chat is with it.
            store.open.toList().forEach { it.end() }
            store.open.clear()
            shim.delete()
            store.refresh()
            until("alone") { store.there == listOf(ChatWho.OpenCode) }
            assertEquals(ChatWho.OpenCode, store.openNew().who)
            store.current!!.chooseWho(ChatWho.Claude)
            LiveScreen(context, out).use { screen ->
                screen.show { App() }
                screen.pass()
                assertEquals("installed while it was open", ChatWho.OpenCode, store.current!!.who)
            }
            store.beginOn(ChatTopic(readOnly = true), ChatWho.Claude, null)
            store.withWhoIsThere(store.current!!)
            assertEquals(ChatWho.OpenCode to ChatMode.Plan, store.current!!.who to store.current!!.mode)
        } finally {
            store.open.toList().forEach { it.end() }
            proot.delete()
            signs.first().delete()
            shim.writeText("")
        }
    }

    /** Notifications that say what's so now, are heard when that's of use, and let nothing be agreed to unseen. */
    private fun toldRight() {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()

        fun chats() = nm.activeNotifications.filter { it.id != dev.omalauncher.chat.ChatNotice.ALL }

        fun now() = chats().single().notification

        fun titles() = now().actions.map { it.title.toString() }

        fun words() = android.app.Notification.MessagingStyle.Message.getMessagesFromBundleArray(now().extras.getParcelableArray(android.app.Notification.EXTRA_MESSAGES)).last().text.toString()

        fun heard() = now().groupAlertBehavior != android.app.Notification.GROUP_ALERT_SUMMARY

        fun ask(
            s: ChatSession,
            id: String,
            command: String,
            agent: String = "",
        ) = s.read(JSONObject().put("type", "control_request").put("request_id", id).put("request", JSONObject().put("subtype", "can_use_tool").put("tool_name", "Bash").put("input", JSONObject().put("command", command).put("description", "Убрать старое")).put("agent_id", agent)))

        fun cancel(
            s: ChatSession,
            id: String,
        ) = s.read(JSONObject().put("type", "control_cancel_request").put("request_id", id))
        val s = working()
        store.shown = false
        // Its end is what matters, and it isn't there to read.
        ask(s, "n1", "cd ~/claude && for f in *.owl; do owl-check \"\$f\"; done\n" + List(12) { "cp /tmp/shots/widget-$it.png ~/claude/preview/" }.joinToString("\n") + "\nrm -r ~/claude")
        println("toldRight: " + words().replace("\n", " / "))
        assertEquals(listOf("Отклонить", "Прочитать целиком", "Иначе"), titles())
        assertEquals(WORK, shadowOf(now().actions[1].actionIntent).savedIntent.getStringExtra("id"))
        assertTrue(words(), words().endsWith("…") && words().lines().size <= 9)
        // At a large font less of it is seen.
        val middling = "cp -r ~/claude/widgets/weather ~/claude/widgets/old && rm -r ~/claude/widgets/weather/cache ~/claude/widgets/weather/tmp"
        ask(s, "n2", middling)
        assertEquals(listOf("Отклонить", "Разрешить", "Иначе"), titles())
        assertFalse(s.asks.last().fits("Ждёт разрешения\nУбрать старое", 2f))
        // No longer asked, the other is told of, and then nothing is.
        cancel(s, "n2")
        assertTrue("Прочитать целиком" in titles())
        cancel(s, "n1")
        assertEquals(0, nm.activeNotifications.size)

        // Looked at and left, the question is there without a sound.
        ask(s, "n3", "ls")
        assertTrue(heard())
        store.shown = true
        assertEquals(0, nm.activeNotifications.size)
        store.shown = false
        assertFalse(heard())
        assertEquals(listOf("Отклонить", "Разрешить", "Иначе"), titles())
        // Put away, it stays away.
        nm.cancelAll()
        store.shown = false
        assertEquals(0, nm.activeNotifications.size)
        cancel(s, "n3")

        // What ended in the background: nothing to say, a part of it, and the last.
        fun tasks(vararg ids: String) = s.read(JSONObject().put("type", "system").put("subtype", "background_tasks_changed").put("tasks", JSONArray(ids.map { JSONObject().put("task_id", it).put("description", "Задача $it") })))

        fun woke(answer: String) {
            stream(s, """{"type":"message_start"}""")
            s.read(JSONObject().put("type", "result").put("result", answer))
        }
        tasks("t1", "t2")
        s.read(JSONObject("""{"type":"result","result":"Запустил обе."}"""))
        nm.cancelAll()
        woke("")
        woke("[quiet] Закончилась старая загрузка.")
        assertEquals(0, nm.activeNotifications.size)
        tasks("t2")
        woke("Первая готова.")
        assertFalse(heard())
        tasks()
        woke("Обе готовы.")
        assertTrue(heard())

        // Two chats are together.
        store.shown = true
        store.openSaved(store.saved.first { it.id == id(2) })
        val two = store.current!!
        settle { two.items.isNotEmpty() }
        store.shown = false
        woke("Ещё раз.")
        stream(two, """{"type":"message_start"}""")
        two.read(JSONObject("""{"type":"result","result":"И здесь."}"""))
        assertEquals(2, chats().size)
        val all = nm.activeNotifications.single { it.id == dev.omalauncher.chat.ChatNotice.ALL }.notification
        assertTrue(all.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0 && chats().all { it.notification.group == all.group })
        store.mark(WORK, true)
        assertEquals(1, chats().size)
        assertEquals(2, nm.activeNotifications.size)
        store.mark(id(2), true)
        assertEquals(0, nm.activeNotifications.size)

        // Without a connection it goes on with that, at a touch; what can't be gone on with from here has no button for it.
        fun broke(why: String) {
            stream(two, """{"type":"message_start"}""")
            two.read(JSONObject().put("type", "assistant").put("is_api_error_message", true).put("message", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", why)))))
            two.read(JSONObject().put("type", "result").put("is_error", true).put("result", why))
        }
        broke("Prompt is too long")
        assertEquals(null, now().actions)
        broke("API Error: Can't reach the API server — check your internet or DNS (ENOTFOUND)")
        assertEquals(listOf("Когда будет связь", "Ответить"), titles())
        now().actions[0].actionIntent.send()
        settle { id(2) in store.net.waits }
        assertEquals(listOf("Не продолжать"), titles())
        println("toldRight: " + words().replace("\n", " / "))
        assertTrue(context.getString(R.string.chat_net_planned) in words())
        now().actions[0].actionIntent.send()
        settle { store.net.waits.isEmpty() }
        assertEquals(listOf("Когда будет связь", "Ответить"), titles())
        // Gone on otherwise, it's no news, also once the launcher has begun anew.
        val after = ChatStore(context, Proot(context, launcherBinds(context)))
        after.past(WORK)
        assertEquals(1, nm.activeNotifications.size)
        after.past(id(2))
        assertEquals(0, nm.activeNotifications.size)
        store.shown = true
    }

    /** What's in the background: for how long, whether it still moves, and how it ended. */
    private fun behindLong() {
        fun began(id: String) = "Command running in background with ID: $id. Output is being written to: /root/tasks/$id.output. You will be notified when it completes."

        fun notice(
            id: String,
            how: String,
            summary: String,
        ) = "<task-notification>\n<task-id>$id</task-id>\n<status>$how</status>\n<summary>$summary</summary>\n</task-notification>"
        chat(id(7), "Новая версия", 1) {
            user("Собери новую версию", 90)
            tool("w1", "Bash", JSONObject().put("command", "./build --release").put("description", "Собрать версию для телефона"), 89)
            result("w1", began("c1x"), 89)
            tool("w2", "Bash", JSONObject().put("command", "./upload").put("description", "Загрузить снимки"), 88)
            result("w2", began("c2x"), 88)
            say("Собираю и загружаю.", 88)
            user(notice("c2x", "failed", "Background command \"Загрузить снимки\" failed with exit code 1"), 60)
            say("Снимки не загрузились: нет места. Сборка идёт дальше.", 59)
            user(notice("c1x", "stopped", "Background shell command didn't finish before the previous session ended"), 30)
            say("Сборка прервалась, запускаю снова.", 29)
            user(notice("c0x", "stopped", "3 background shell command tasks didn't finish before the previous session ended"), 20)
            say("Старые задачи больше не нужны.", 19)
        }
        val out = File(context.filesDir, "arch/root/tasks").apply { mkdirs() }
        File(out, "c1x.output").writeText("> Task :app:compileReleaseKotlin\n> Task :app:minifyRelease\n")
        File(out, "c1x.output").setLastModified(now - 12 * 60_000L)
        File(out, "c2x.output").writeText("shot-01.png ok\nshot-02.png ok\nerror: no space left on device\n")
        store.refresh()
        settle { store.saved.size == 6 }
        store.openSaved(store.saved.first { it.id == id(7) })
        val s = store.current!!
        settle { s.items.size > 2 }
        val ended = s.items.filterIsInstance<ChatItem.Woke>().flatMap { it.ended }
        val how = dev.omalauncher.chat.ChatEnded.How.entries
        assertEquals(listOf("Загрузить снимки" to how[1], "Собрать версию для телефона" to how[4], "" to how[4]), ended.map { it.about to it.how })
        shot("167-behind-ended") { App() }
        shot("168-behind-failed", long = true) { Over { dev.omalauncher.ui.chat.TaskSheet(store, s, dev.omalauncher.chat.ChatTask("c2x", "Загрузить снимки")) {} } }
        s.read(JSONObject("""{"type":"system","subtype":"init","session_id":"${id(7)}","permissionMode":"auto"}"""))
        s.read(JSONObject("""{"type":"system","subtype":"task_started","task_id":"c1x","task_type":"local_bash","description":"Собрать версию для телефона"}"""))
        s.read(JSONObject("""{"type":"system","subtype":"background_tasks_changed","tasks":[{"task_id":"c1x","description":"Собрать версию для телефона"}]}"""))
        assertTrue(s.tasks.single().at >= now)
        s.tasks[0] = s.tasks[0].copy(at = now - 75 * 60_000L)
        shot("169-behind-quiet", long = true) { Over { dev.omalauncher.ui.chat.TaskSheet(store, s, s.tasks[0]) {} } }
        store.show(null)
        shot("169-list-behind") { App() }
    }

    /** Leave and questions: long ones, several at once, and answers half given. */
    private fun asking() {
        val s = working()

        fun ask(
            id: String,
            tool: String,
            input: JSONObject,
            agent: String = "",
        ) = s.read(JSONObject().put("type", "control_request").put("request_id", id).put("request", JSONObject().put("subtype", "can_use_tool").put("tool_name", tool).put("input", input).put("agent_id", agent).put("permission_suggestions", JSONArray("""[{"type":"addRules"}]"""))))
        val long = "cd ~/claude/widgets && for f in *.owl; do owl-check \"\$f\" --size 4x2 --theme light --out \"/tmp/shots/\$(basename \"\$f\" .owl).png\" || echo \"\$f\" >> /tmp/failed; done\n" + List(30) { "cp /tmp/shots/widget-$it.png ~/claude/widgets/preview/" }.joinToString("\n")
        ask("p1", "Bash", JSONObject().put("command", long).put("description", "Проверить все виджеты и сохранить картинки"))
        ask("p2", "Bash", JSONObject().put("command", "rm -r /tmp/shots"), agent = "behind1")
        assertEquals(long, s.asks[0].detail)
        shot("134-permission-long") { App() }
        // Claude is done, and its agent in the background still waits.
        s.read(JSONObject("""{"type":"result","result":"Готово."}"""))
        assertEquals(listOf("p2"), s.asks.map { it.id })
        shot("135-agent-waits") { App() }
        s.read(JSONObject("""{"type":"control_cancel_request","request_id":"p2"}"""))
        assertTrue(s.asks.isEmpty())
        ask("p3", "Write", JSONObject().put("file_path", "/root/big.txt").put("content", "x".repeat(50_000)))
        assertTrue(s.asks.single().more > 9_000)
        s.read(JSONObject("""{"type":"control_cancel_request","request_id":"p3"}"""))

        s.items.add(ChatItem.User(-40, "Доделай плитку", emptyList()))
        stream(s, """{"type":"message_start"}""")
        ask(
            "q1",
            "AskUserQuestion",
            JSONObject("""{"questions":[{"question":"Что показать на плитке?","multiSelect":true,"options":[{"label":"Ветер","description":"Скорость и направление"},{"label":"Дождь","description":"Когда начнётся и закончится"},{"label":"Влажность","description":"Одним числом"}]},{"question":"Цвет?","options":[{"label":"Серый"},{"label":"Синий"}]}]}"""),
        )
        val q = s.asks.single()
        q.picks[0] = listOf("Ветер", "Влажность")
        q.own[0].edit { append("и давление") }
        shot("136-question-many") { App() }
        // It's there after a look at another chat.
        store.show(null)
        store.show(s)
        Palette.apply(LIGHT)
        shot("137-question-light") { App() }
        q.tell("Дождь")
        assertEquals(listOf(listOf("Дождь"), "", 1), listOf(q.picks[0], q.own[0].text.toString(), q.at))
        s.read(JSONObject("""{"type":"control_cancel_request","request_id":"q1"}"""))

        // Claude Code's words for an error come whole, not as an answer of Claude's.
        stream(s, """{"type":"content_block_start","content_block":{"type":"text"}}""")
        stream(s, """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Плитка почти готова, осталось"}}""")
        s.read(JSONObject("""{"type":"assistant","error":"authentication_failed","is_api_error_message":true,"message":{"content":[{"type":"text","text":"Failed to authenticate. API Error: 401 OAuth token has expired"}]}}"""))
        s.read(JSONObject("""{"type":"result","is_error":true,"result":"Failed to authenticate. API Error: 401 OAuth token has expired"}"""))
        assertEquals("Плитка почти готова, осталось", (s.items[s.items.lastIndex - 1] as ChatItem.Reply).text)
        shot("138-signed-out") { App() }
    }

    @Composable
    private fun App() = ChatScreen(store, onEdit = {}, onFolder = {}, onLogin = {}, onExit = {})

    private fun shot(
        name: String,
        touch: Touch? = null,
        pull: Float = 0f,
        /** For what takes more frames to come to be. */
        long: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
        // Frames come with the clock this moves; by themselves they'd come until the pulsing dot stops, which it never does.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = screen.get()
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val view = activity.window.decorView
        view.setBackgroundColor(android.graphics.Color.MAGENTA)
        activity.setContent { content() }
        val density = context.resources.displayMetrics.density
        val bars =
            WindowInsetsCompat
                .Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (60 * density).toInt(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (24 * density).toInt()))
                .build()

        // One for all frames: see LiveScreen.
        var frame: Bitmap? = null

        fun pass(times: Int) =
            repeat(times) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
                Thread.sleep(3)
                // Where things are is only told when they're drawn.
                if (long) {
                    val w = view.width.coerceAtLeast(1)
                    val h = view.height.coerceAtLeast(1)
                    val to = frame?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { frame = it }
                    view.draw(Canvas(to))
                }
            }
        // The window says it has none at first.
        repeat(3) {
            pass(5)
            view.dispatchApplyWindowInsets(bars.toWindowInsets()!!)
        }
        pass(if (long) 40 else 15)
        if (touch != null) {
            val down = SystemClock.uptimeMillis()

            fun send(
                action: Int,
                at: Long,
            ) = MotionEvent.obtain(down, at, action, touch.x, touch.y, 0).let {
                view.dispatchTouchEvent(it)
                it.recycle()
            }
            send(MotionEvent.ACTION_DOWN, down)
            pass(if (touch.long) 40 else 1)
            // Compose counts a long press by the real clock.
            if (touch.long) {
                Thread.sleep(700)
                pass(5)
            }
            send(MotionEvent.ACTION_UP, SystemClock.uptimeMillis())
            pass(if (long) 40 else 25)
            if (pull > 0) {
                fun finger(
                    action: Int,
                    y: Float,
                ) = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 500f, y, 0).let {
                    view.dispatchTouchEvent(it)
                    it.recycle()
                }
                finger(MotionEvent.ACTION_DOWN, 1000f)
                for (i in 1..14) {
                    pass(1)
                    finger(MotionEvent.ACTION_MOVE, 1000f + pull * i / 14)
                }
                pass(3)
                finger(MotionEvent.ACTION_UP, 1000f + pull)
                pass(25)
            }
        }
        assertTrue("$name has no size", view.width > 0 && view.height > 0)
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        picture.recycle()
        frame?.recycle()
        screen.pause().stop().destroy()
        println("shot $name")
    }

    private fun settle(done: () -> Boolean) {
        repeat(400) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (done()) return
            Thread.sleep(20)
        }
        throw AssertionError("never came to be")
    }

    private inner class Lines {
        val lines = ArrayList<String>()

        private fun add(
            type: String,
            content: Any,
            minutesAgo: Int,
        ) {
            val uuid = "line${lines.size}-${System.nanoTime()}"
            lines +=
                JSONObject()
                    .put("parentUuid", last ?: JSONObject.NULL)
                    .put("type", type)
                    .put("uuid", uuid)
                    .put("sessionId", "SESSION")
                    .put("cwd", "/root/claude")
                    .put("timestamp", Instant.ofEpochMilli(now - minutesAgo * 60_000L).toString())
                    .put("message", JSONObject().put("role", type).put("content", content))
                    .toString()
            last = uuid
        }

        private var last: String? = null

        private fun block(vararg fields: Pair<String, Any>) = JSONArray().put(JSONObject().apply { for ((k, v) in fields) put(k, v) })

        fun user(
            text: String,
            ago: Int,
        ) {
            add("user", text, ago)
            lines += JSONObject().put("type", "last-prompt").put("lastPrompt", text).toString()
        }

        fun say(
            text: String,
            ago: Int,
        ) = add("assistant", block("type" to "text", "text" to text), ago)

        fun thinking(
            text: String,
            ago: Int,
        ) = add("assistant", block("type" to "thinking", "thinking" to text), ago)

        fun tool(
            id: String,
            name: String,
            input: JSONObject,
            ago: Int,
        ) = add("assistant", block("type" to "tool_use", "id" to id, "name" to name, "input" to input), ago)

        fun picture(
            id: String,
            data: String,
            ago: Int,
        ) = add("user", block("type" to "tool_result", "tool_use_id" to id, "content" to block("type" to "image", "source" to JSONObject().put("type", "base64").put("data", data))), ago)

        fun failedResult(
            id: String,
            text: String,
            ago: Int,
        ) = add("user", block("type" to "tool_result", "tool_use_id" to id, "content" to text, "is_error" to true), ago)

        fun result(
            id: String,
            text: String,
            ago: Int,
        ) = add("user", block("type" to "tool_result", "tool_use_id" to id, "content" to text), ago)
    }

    private fun chat(
        id: String,
        title: String,
        minutesAgo: Int,
        write: Lines.() -> Unit,
    ) {
        val dir = File(context.filesDir, "arch/root/.claude/projects/" + if (id == id(3)) "-root" else "-root-claude").apply { mkdirs() }
        val all = Lines().apply(write).lines + JSONObject().put("type", "custom-title").put("customTitle", title).toString()
        val cwd = if (id == id(3)) "/root" else "/root/claude"
        File(dir, "$id.jsonl").apply {
            writeText(all.joinToString("\n", postfix = "\n").replace("\"SESSION\"", "\"$id\"").replace("\"/root/claude\"", "\"$cwd\"").replace("\"\\/root\\/claude\"", "\"$cwd\""))
            setLastModified(now - minutesAgo * 60_000L)
        }
    }

    /** In the picture's own pixels. */
    private class Touch(
        val x: Float,
        val y: Float,
        val long: Boolean = false,
    )

    private companion object {
        val MORE = Touch(879f, 220f)
        val HEADER = Touch(300f, 220f)
        val MODEL = Touch(519f, 1982f)
        val PLUS = Touch(105f, 1982f)
        val LIMITS = Touch(759f, 220f)
        val FOLD = Touch(300f, 1512f)
        val QUEUED = Touch(250f, 1700f)
        val OTHER_DAY = Touch(712f, 1198f)
        val FIRST = Touch(300f, 745f, long = true)

        fun id(n: Int) = "00000000-0000-0000-0000-00000000000$n"

        val WORK = id(1)

        val NAMES = listOf("Catalog", "Order", "Basket", "Delivery", "Payment", "Receipt", "Settings")

        const val KOTLIN =
            "/** Товары, которые можно купить. */\n@Composable\ninternal fun Catalog(items: List<Item>, limit: Int = 20) {\n    // Без цены не показываем.\n    val shown = items.filter { it.price > 0 }.take(limit)\n" +
                "    if (shown.isEmpty()) return Empty(\"Пока пусто\")\n    for (item in shown) Row(item.name, item.price)\n}\n\n"

        const val PYTHON =
            "import json\n\n# Самые дешёвые\ndef cheap(path, limit=20):\n    \"\"\"Читает товары из файла.\"\"\"\n    with open(path) as f:\n        out = [one for one in json.load(f) if one[\"price\"]]\n    return out\n\n"

        const val PAGE = "<!-- Карточка -->\n<div class=\"card\" id=item>\n  <b>Чай</b>\n</div>\n<style>\n  .card { color: #2c2525; padding: 16px; }\n</style>\n"

        const val SETTINGS = "# Оформление\n[terminal]\nfont = \"JetBrains Mono\"\nsize = 14\nbold = true\n"

        const val COMMAND = "# Собрать и проверить\nfor f in *.owl; do\n  owl-check \"\$f\" --width 320 || echo \$f\ndone\n"

        const val ANSWER =
            "**Готово:** вокруг текста теперь 16, и он не прилипает к краю.\n\n### Что изменил\n\n- Отступ виджета: `padding: 16`\n- Углы остались прежними\n- [x] Проверил на узкой плитке\n\n" +
                "| Где | Было | Стало |\n|---|---|---|\n| Края | 0 | 16 |\n| Между строк | 4 | 8 |\n\n```owl\nwidget \"weather\" {\n  padding: 16\n  size: 4x2\n}\n```\n\n" +
                "> Виджет лежит в `~/.config/omalauncher/widgets/weather.owl`."

        /** Claude Code's part of the talk, as far as messages go: in what order it says that it has one, and what it does with those that wait. */
        val PROOT_OF_CODEX =
            """
            #!/usr/bin/python3
            import os, shlex, sys
            bridge, said = next((b, a) for a in sys.argv for b in ("codex-chat.py ", "acp-chat.py ") if b in a)
            os.environ.update(HOME="@ROOT", PATH="/usr/bin:/bin", FAKE_LOG="@LOG", CODEX_CHAT_PROGRAM="@FAKE", ACP_CHAT_PROGRAM="@FAKE", CODEX_CHAT_CWD="/root", PYTHONDONTWRITEBYTECODE="1")
            os.execv("/usr/bin/python3", ["python3", "@BRIDGE" + bridge.strip()] + shlex.split(said.split(bridge, 1)[1]))
            """.trimIndent()

        val CLAUDE =
            """
            #!/usr/bin/python3
            import sys, json, os, re, time
            log = open("LOG", "a")
            def out(**o): print(json.dumps(o), flush=True)
            def event(**e): out(type="stream_event", event=e)
            sid = (re.findall(r"--resume '?([0-9a-f-]{36})", " ".join(sys.argv)) or ["00000000-0000-0000-0000-0000000000aa"])[0]
            queue, at_work = [], False
            def once(name):
                if os.path.exists("LOG." + name): return False
                open("LOG." + name, "w").close()
                return True
            def begin(m):
                global at_work
                text, uuid = m["message"]["content"], m["uuid"]
                if "silent" in text: return
                for word in ("die once", "die again"):
                    if word in text and once(word.replace(" ", "")): os.kill(os.getpid(), 9)
                out(type="system", subtype="init", session_id=sid, permissionMode="default")
                out(type="system", subtype="status", status="requesting", user_message_uuids=[uuid])
                if "no net" in text:
                    out(type="system", subtype="api_retry", attempt=1, max_retries=10, error_status=None, error="unknown")
                    while not os.path.exists("LOG.go"): time.sleep(0.02)
                    why = "API Error: Can't reach the API server — check your internet or DNS (ENOTFOUND)"
                    out(type="assistant", parent_tool_use_id=None, error="server_error", is_api_error_message=True, message=dict(content=[dict(type="text", text=why)]))
                    return out(type="result", is_error=True, result=why)
                out(type="user", isReplay=True, uuid=uuid, message=m["message"])
                event(type="message_start")
                if "work on" in text:
                    at_work = True
                    return
                def words(some):
                    event(type="content_block_start", content_block=dict(type="text"))
                    event(type="content_block_delta", delta=dict(type="text_delta", text=some))
                def said(some): out(type="assistant", parent_tool_use_id=None, message=dict(content=[dict(type="text", text=some)]))
                def again(): out(type="system", subtype="api_retry", attempt=1, max_retries=10, error_status=None, error="unknown")
                if "break off" in text:
                    whole = "All at once"
                    if "whole" in text:
                        words("All at")
                        again()
                    else:
                        whole = "Half of the answer, and the rest"
                        event(type="content_block_start", content_block=dict(type="thinking"))
                        again()
                        while not os.path.exists("LOG.go1"): time.sleep(0.02)
                        event(type="message_start")
                        words("Half of the")
                        again()
                        while not os.path.exists("LOG.go2"): time.sleep(0.02)
                        event(type="message_start")
                        words(whole)
                    said(whole)
                    return out(type="result", is_error=False, result=whole)
                event(type="content_block_start", content_block=dict(type="text"))
                event(type="content_block_delta", delta=dict(type="text_delta", text="Answer to " + text))
                out(type="result", is_error=False, result="Answer to " + text)
            for line in sys.stdin:
                log.write(line); log.flush()
                m = json.loads(line)
                if m["type"] == "user":
                    if at_work: queue.append(m)
                    else: begin(m)
                elif m["type"] == "control_request":
                    r = m["request"]; kind = r["subtype"]; answer = None
                    if kind == "cancel_async_message":
                        left = [q for q in queue if q["uuid"] != r["message_uuid"]]
                        answer = dict(cancelled=len(left) < len(queue)); queue = left
                    elif kind == "interrupt": answer = dict(still_queued=[q["uuid"] for q in queue])
                    elif kind == "set_permission_mode" and r["mode"] != "auto": answer = dict(mode=r["mode"])
                    out(type="control_response", response=dict(subtype="error" if answer is None else "success", request_id=m["request_id"], response=answer))
                    if kind == "interrupt" and at_work:
                        at_work = False
                        out(type="result", is_error=False, result="")
                        if queue: begin(queue.pop(0))
            """.trimIndent()
        val LONG_MESSAGE = "Первое: погода на узкой плитке. Текст прилипает к краю, а влажность уезжает на вторую строку.\n\nВторое: музыка. Обложку сделай крупнее, название пусть занимает две строки, если не влезает в одну.\n\nТретье: проверь обе плитки в светлой и тёмной теме и покажи картинками, что получилось."

        const val LISTS =
            "## Что осталось\n\n1. **Виджет погоды.** Отступы готовы, осталось проверить:\n   - узкую плитку;\n   - светлую тему, её файл `~/.config/omalauncher/style/style.toml:12`.\n\n   Проверяется одной командой:\n\n   ```sh\n   owl-check weather.owl --width 320 --theme light --out /tmp/weather-light.png\n   ```\n\n2. **Резервная копия.** Лежит в [архиве за ноябрь](/sdcard/Download/Копия (2).zip).\n10. Последнее\n\n" +
                "Письмо можно отправить так:\n\n> **Привет!**\n>\n> - виджет готов\n> - копия сделана\n>\n> Подробности на https://example.com/wiki/Погода_(виджет).\n\n- [x] Отступы\n- [ ] Светлая тема"

        const val TABLES =
            "Коротко:\n\n| Что | Итог |\n|---|---|\n| Размер | 4 МБ |\n| Скорость | быстрее прежнего примерно вдвое, если телефон не греется |\n\nПо месяцам:\n\n| Месяц | Сборок | Ушло минут |\n|:--|--:|--:|\n| Октябрь | 8 | 96 |\n| Ноябрь | 41 | 1 240 |\n\nПодробно:\n\n" +
                "| № | Что не так | Как лучше | Важность |\n|---|---|---|---|\n| 1 | Кнопка меньше пальца, и по ней не попасть с первого раза | Сделать её высотой 48 и оставить вид прежним | высокая |\n| 2 | Подпись серая на сером | Затемнить до контраста 4,5 | средняя |"

        const val MODELS =
            """[{"value":"default","displayName":"Default","description":"Opus 5.5 · Best for everyday, complex tasks","supportedEffortLevels":["low","medium","high","xhigh","max"]},
            {"value":"opus","displayName":"Opus 5.5","description":"For complex work"},{"value":"fable","displayName":"Fable 5.2","description":"For your toughest challenges"},
            {"value":"sonnet","displayName":"Sonnet 5.5","description":"Most efficient"},{"value":"haiku","displayName":"Haiku 5.5","description":"Fastest"},
            {"value":"claude-sonnet-5","displayName":"Sonnet 5","description":"Older"}]"""

        const val COMMANDS = """[{"name":"compact","description":"Сжать разговор"},{"name":"context","description":"Show what fills the context"},{"name":"color","description":"Set the prompt bar color for this session"},{"name":"code-review","description":"Review the changes"}]"""

        val DARK =
            mapOf("mode" to "dark", "accent" to "#f38d70", "muted" to "#72696a", "background" to "#2c2525", "lighter_background" to "#3d2f2a", "foreground" to "#e6d9db", "dark_foreground" to "#72696a", "red" to "#fd6883", "green" to "#adda78")

        /** The theme "claude", as in assets/themes. */
        val THEME_DARK =
            mapOf("mode" to "dark", "accent" to "#d97757", "muted" to "#8c8c8c", "background" to "#181818", "lighter_background" to "#252525", "foreground" to "#efefef", "dark_foreground" to "#8c8c8c", "red" to "#e5675f", "green" to "#83b88a")

        val THEME_LIGHT =
            mapOf("mode" to "light", "accent" to "#b9532f", "muted" to "#6b6a65", "background" to "#faf9f5", "lighter_background" to "#ffffff", "foreground" to "#141413", "dark_foreground" to "#6b6a65", "red" to "#c0392b", "green" to "#3f7d4a")

        val LIGHT =
            mapOf("mode" to "light", "accent" to "#b94a2a", "muted" to "#c9b6ac", "background" to "#fffaf7", "lighter_background" to "#f3e8e1", "foreground" to "#2c2525", "dark_foreground" to "#796a64", "red" to "#c22f4a", "green" to "#4a761c")
    }
}

private const val PARTS = 4

class ChatShots1 : ChatShots() {
    override val part = 1
}

class ChatShots2 : ChatShots() {
    override val part = 2
}

class ChatShots3 : ChatShots() {
    override val part = 3
}
