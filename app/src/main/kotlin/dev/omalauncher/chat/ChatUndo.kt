package dev.omalauncher.chat

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.upgrade.writeAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.RecursiveTask
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

private const val TAG = "chat-undo"

/** A file that would go back to what it was before a message. */
@Immutable
data class ChatUndone(
    val path: String,
    val what: What,
    /** Somebody changed it after Claude did: going back loses that too. */
    val later: Boolean = false,
    /** Another chat worked at the same time, or this one only waited for something, so it may be somebody else's. */
    val shared: Boolean = false,
    /** Too big to have been kept. */
    val lost: Boolean = false,
) {
    enum class What { Changed, Created, Deleted, Commits }
}

/**
 * Fork: what the files were before each message, so that going back in a chat takes back all that Claude did to them, by
 * commands too; Claude Code's own rewind knows only of its edits.
 *
 * The files under [roots] are looked at when a message goes to Claude and when its turn ends. Contents are kept once
 * each, packed, in [dir], outside Linux; the log has what changed between two looks and which messages were worked on
 * meanwhile. Folders that only hold what can be made again are one thing, without what's in them.
 */
class ChatUndo(
    /** Guest paths and where they are. */
    private val roots: () -> List<Pair<String, File>>,
    private val dir: File,
) {
    /** [kind]: f a file, l a link, b a file too big to keep, d a folder taken as one, p any other, x a file of another app. [text]: its hash, or where it leads. */
    private class Held(
        val kind: Char,
        val mode: Int,
        val size: Long,
        val text: String,
    ) {
        fun same(other: Held?) = other != null && kind == other.kind && text == other.text && size == other.size

        override fun toString() = "$kind:$mode:$size:$text"
    }

    private fun held(s: String): Held {
        val (kind, mode, size, text) = s.split(':', limit = 4)
        return Held(kind[0], mode.toInt(), size.toLong(), text)
    }

    /** [stamp] is empty when the file could have been written again in the same moment. */
    private class Entry(
        val stamp: String,
        val held: Held,
    )

    private class Change(
        val path: String,
        val before: Held?,
        val after: Held?,
    )

    private class Look(
        val at: Long,
        /** Messages worked on since the look before. */
        val tags: Set<String>,
        /** The message that went to Claude right after. */
        val begins: String?,
        val changes: List<Change>,
    )

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, TAG).apply { isDaemon = true } }

    // All on the worker.
    private val index = HashMap<String, Entry>()
    private val log = ArrayList<Look>()
    private val working = HashMap<Any, String>()

    /** Of those, the ones whose Claude only waits for something in the background. */
    private val waiting = HashSet<Any>()

    /** Worked on when the launcher went away. */
    private var left = emptySet<String>()
    private var loaded = false

    private val indexFile = File(dir, "index")
    private val placesFile = File(dir, "places")
    private val logFile = File(dir, "log")
    private val workingFile = File(dir, "working")
    private val blobs = File(dir, "blobs")
    private val asides = File(dir, "aside")

    /** Counts looks, for what's shown to be asked for again. */
    var looks by mutableIntStateOf(0)
        private set

    /** The first look reads everything, so it's better before there's a message to send; what's known is read too. */
    fun prepare() =
        worker.execute {
            runCatching {
                if (indexFile.isFile) load() else look(emptySet(), null)
            }.onFailure { Log.w(TAG, "can't look at the files", it) }
        }

    private var aheadAt = 0L

    /** A message is being written: what changed until now is seen to meanwhile, and there's little left when it goes. */
    @MainThread
    fun ahead(others: Boolean) {
        val now = System.currentTimeMillis()
        if (now - aheadAt < AHEAD_MS) return
        aheadAt = now
        worker.execute { runCatching { look(now(others), null) }.onFailure { Log.w(TAG, "can't look at the files", it) } }
    }

    /** [who] is about to work on the message [uuid]; [then] sends it. Other windows' Claudes at work are [others]. */
    @MainThread
    fun begin(
        who: Any,
        uuid: String,
        others: Boolean,
        then: () -> Unit = {},
    ) {
        // Fork: a chat on another computer changes files there, which aren't these.
        if (who is ChatSession && who.device != null) return then()
        val sent = AtomicBoolean()

        fun send() {
            if (sent.compareAndSet(false, true)) main.post(then)
        }
        val asked = System.currentTimeMillis()
        // A message doesn't wait for long; going back to it is then left to Claude Code.
        val late = Runnable { if (sent.compareAndSet(false, true)) then() }
        main.postDelayed(late, WAIT_MS)
        worker.execute {
            fun go() {
                waiting -= who
                if (working[who] != uuid) {
                    working[who] = uuid
                    saveWorking()
                }
                main.removeCallbacks(late)
                send()
            }
            runCatching { look(now(others), uuid, { !sent.get() }, ::go, asked) }.onFailure { Log.w(TAG, "can't look at the files", it) }
            go()
            main.post { looks++ }
        }
    }

    /** [who] is done for now and goes on when something in the background is over. What's changed until then may be anybody's. */
    @MainThread
    fun pause(
        who: Any,
        others: Boolean,
    ) = worker.execute {
        if (who !in working || who in waiting) return@execute
        runCatching { look(now(others), null) }.onFailure { Log.w(TAG, "can't look at the files", it) }
        waiting += who
    }

    @MainThread
    fun end(
        who: Any,
        others: Boolean,
    ) = worker.execute {
        if (who !in working) return@execute
        runCatching { look(now(others), null) }.onFailure { Log.w(TAG, "can't look at the files", it) }
        working -= who
        waiting -= who
        saveWorking()
        main.post { looks++ }
    }

    private val differ = Executors.newSingleThreadExecutor { Thread(it, "chat-diff").apply { isDaemon = true } }
    private val diffs = LruCache<String, LineDiff>(200)

    /**
     * What was done to files for [messages], and which of them that's known for: those being worked on aren't yet. What
     * another chat at work then may have done is only there if it's [named], and so are the phone's files, where other
     * programs put theirs, too. A repository's copy isn't Claude's writing:
     * its files are only there once they change, and [then] gets what came with it last.
     */
    @MainThread
    fun did(
        messages: Set<String>,
        named: (String) -> Boolean,
        then: (List<FileChange>, Set<String>, Set<String>) -> Unit,
    ) = did(messages, named, { files, known, brought -> Triple(files, known, brought) }) { (files, known, brought) -> then(files, known, brought) }

    /** [sum] makes of it what [then] gets, not on the screen's thread. */
    @MainThread
    fun <T> did(
        messages: Set<String>,
        named: (String) -> Boolean,
        sum: (List<FileChange>, Set<String>, Set<String>) -> T,
        then: (T) -> Unit,
    ) = worker.execute {
        val began = System.currentTimeMillis()
        val known = HashSet<String>()
        val brought = HashSet<String>()
        val times = HashMap<String, Long>()
        val runs = LinkedHashMap<String, ArrayList<Change>>()
        runCatching {
            load()
            val now = working.values + left
            log.mapNotNullTo(known) { look -> look.begins?.takeIf { it in messages && it !in now } }
            for (look in log) {
                if (look.tags.none { it in known }) continue
                val shared = look.tags.any { it !in messages }
                val copies = copies(look)
                for (c in look.changes) {
                    if (".git/" in c.path || outside(c.path) || listOfNotNull(c.before, c.after).none { it.kind in "flb" } || (shared || c.path.startsWith(PHONE)) && !named(c.path) || foreign(c.path)) continue
                    if ((c.before == null || c.after == null) && copies.any { c.path.startsWith(it) }) {
                        brought += c.path
                        continue
                    }
                    times[c.path] = look.at
                    val run = runs.getOrPut(c.path) { ArrayList() }
                    val last = run.lastOrNull()
                    // What somebody else did in between isn't Claude's.
                    if (last != null && (last.after?.same(c.before) ?: (c.before == null))) run[run.lastIndex] = Change(c.path, last.before, c.after) else run += c
                }
            }
        }.onFailure { Log.w(TAG, "can't tell what was done", it) }
        val sought = System.currentTimeMillis()
        differ.execute {
            // Each file by itself: in a long chat it's hundreds of them.
            val list =
                runs.toSortedMap().toList().sideBySide { (path, all) ->
                    val run = all.filterNot { it.before?.same(it.after) ?: (it.after == null) }
                    if (run.isEmpty()) return@sideBySide null
                    val parts = run.mapNotNull { runCatching { diff(it) }.getOrNull() }
                    val before = run.first().before
                    val after = run.last().after
                    if (before == null && after == null) return@sideBySide null
                    val what = if (before == null) ChatUndone.What.Created else if (after == null) ChatUndone.What.Deleted else ChatUndone.What.Changed
                    FileChange(path, parts.filter { it.numbered.isNotEmpty() }.map { path + "\n" + it.numbered }, what, parts.sumOf { it.added }, parts.sumOf { it.removed }, times[path] ?: 0)
                }.filterNotNull()
            val told = System.currentTimeMillis()
            val all = sum(list, known, brought)
            val now = System.currentTimeMillis()
            if (now - began >= ChatTimes.LONG_MS) ChatTimes.keep("changes ${now - began} ms: look ${sought - began}, compare ${told - sought}, sum ${now - told}; ${list.size} files, ${messages.size} messages")
            main.post { then(all) }
        }
    }

    /** Folders that came as a copy of a repository, or went as one that others are left of: a clone, or git's own second folder of it. */
    private fun copies(look: Look): List<String> {
        val made = look.changes.filter { it.before == null }.mapTo(HashSet()) { it.path }
        return look.changes.mapNotNull { c ->
            when {
                c.path.endsWith("/.git") && (c.before ?: c.after)?.kind == 'f' && (c.before == null || c.after == null) -> c.path.removeSuffix(".git")
                // "git init" makes no such file, and what's in there is Claude's.
                c.path.endsWith("/.git/packed-refs") && c.path in made && c.path.replaceAfterLast('/', "HEAD") in made -> c.path.removeSuffix(".git/packed-refs")
                else -> null
            }
        }
    }

    /** Whether a change of it would be seen. */
    fun holds(path: String) = roots().any { path.startsWith(it.first + "/") } && !ignored(path) && path.split('/').none { it in MADE_AGAIN }

    private fun diff(c: Change): LineDiff? {
        val key = c.before.toString() + ">" + c.after
        diffs[key]?.let { return it }
        val before = text(c.before) ?: return null
        val after = text(c.after) ?: return null
        return LineDiff.of(before, after).also { diffs.put(key, it) }
    }

    /** Null if it's nothing to read. */
    private fun text(held: Held?): String? {
        if (held == null) return ""
        if (held.kind == 'l') return "→ " + held.text
        if (held.kind != 'f' || held.size > DIFF_BYTES) return null
        val bytes = InflaterInputStream(blob(held.text).inputStream()).use { it.readBytes() }
        return if (bytes.take(8_000).any { it == 0.toByte() }) null else String(bytes, Charsets.UTF_8)
    }

    /** [then] gets what would go back, and whether that's all there is to know of these messages. */
    @MainThread
    fun since(
        messages: Set<String>,
        others: Boolean,
        then: (List<ChatUndone>, Boolean) -> Unit,
    ) = worker.execute {
        val found =
            runCatching {
                look(now(others), null)
                undone(messages).filterNot { (_, c) -> folder(c) }.map { it.first }
            }.onFailure { Log.w(TAG, "can't tell what changed", it) }.getOrDefault(emptyList())
        val whole = log.mapNotNullTo(HashSet()) { it.begins }.containsAll(messages)
        main.post { then(found, whole) }
    }

    /**
     * Puts [paths] back, then lets [more] do its part. [then] gets how many went back and what to call [since] and this
     * with to undo it.
     */
    @MainThread
    fun back(
        messages: Set<String>,
        paths: Set<String>,
        others: Boolean,
        more: ((() -> Unit) -> Unit)? = null,
        then: (Int, String) -> Unit,
    ) {
        val token = BACK + UUID.randomUUID()
        worker.execute {
            val count =
                runCatching {
                    look(now(others), null)
                    putBack(messages, paths, token)
                }.onFailure { Log.w(TAG, "can't put files back", it) }.getOrDefault(0)

            fun done() =
                worker.execute {
                    val all = runCatching { look(setOf(token), null) }.getOrDefault(0)
                    main.post { then(maxOf(count, all), token) }
                }
            if (more == null) done() else main.post { more(::done) }
        }
    }

    private fun now(others: Boolean): Set<String> = working.values.toSet() + left + (if (others || waiting.isNotEmpty()) setOf(OTHERS) else emptySet())

    private fun saveWorking() {
        left = emptySet()
        runCatching { if (working.isEmpty()) workingFile.delete() else workingFile.writeText(working.values.joinToString("\n")) }
    }

    @WorkerThread
    private fun load() {
        if (loaded) return
        loaded = true
        blobs.mkdirs()
        runCatching {
            left = workingFile.takeIf { it.isFile }?.readLines()?.filter { it.isNotEmpty() }?.toSet().orEmpty()
            if (indexFile.isFile) {
                indexFile.forEachLine { line ->
                    val (path, stamp, what) = line.split('\t', limit = 3)
                    index[path] = Entry(stamp, held(what))
                }
            }
            if (logFile.isFile) logFile.forEachLine { line -> runCatching { log += look(JSONObject(line)) } }
            // The index is written after it, and may not have been.
            for (c in log.lastOrNull()?.changes.orEmpty()) {
                val held = index[c.path]?.held
                if (c.after == null) index.remove(c.path) else if (!c.after.same(held)) index[c.path] = Entry("", c.after)
            }
        }.onFailure {
            // Without its whole index it would take what's missing for new.
            Log.w(TAG, "begins anew", it)
            index.clear()
            log.clear()
            logFile.delete()
            indexFile.delete()
        }
    }

    private fun look(o: JSONObject): Look {
        fun set(a: JSONArray) = (0 until a.length()).mapTo(HashSet()) { a.getString(it) }
        val ch = o.getJSONArray("ch")
        return Look(
            o.getLong("at"),
            set(o.getJSONArray("tags")),
            o.optString("begins").ifEmpty { null },
            (0 until ch.length()).map { i ->
                val c = ch.getJSONArray(i)
                Change(c.getString(0), if (c.isNull(1)) null else held(c.getString(1)), if (c.isNull(2)) null else held(c.getString(2)))
            },
        )
    }

    private fun write(look: Look): String {
        val ch = JSONArray()
        for (c in look.changes) ch.put(JSONArray().put(c.path).put(c.before?.toString() ?: JSONObject.NULL).put(c.after?.toString() ?: JSONObject.NULL))
        return JSONObject().put("at", look.at).put("tags", JSONArray(look.tags.toList())).put("begins", look.begins ?: "").put("ch", ch).toString() + "\n"
    }

    /** Within a folder that's one thing or nothing here: what was known of it before that isn't gone. */
    private fun outside(path: String): Boolean {
        var at = path.lastIndexOf('/')
        while (at > 0) {
            val folder = path.substring(0, at)
            if (ignored(folder) || index[folder]?.held?.kind == 'd') return true
            at = folder.lastIndexOf('/')
        }
        return false
    }

    /** How many changed since the last look. [inTime]: whether the message it's for still waits; [ready]: it can go. */
    @WorkerThread
    private fun look(
        tags: Set<String>,
        begins: String?,
        inTime: () -> Boolean = { true },
        ready: () -> Unit = {},
        /** Looks before it were to end first. */
        asked: Long = System.currentTimeMillis(),
    ): Int {
        val turn = System.currentTimeMillis()
        load()
        val first = index.isEmpty()
        // What's in a place it didn't look at before was there before.
        val places = roots().map { it.first }
        val watched = runCatching { placesFile.readLines().toSet() }.getOrDefault(emptySet())
        val unknown = places.filter { place -> place !in watched && index.keys.none { it.startsWith("$place/") } }
        val began = System.currentTimeMillis()
        var reading = 0L
        // Were one thing, and what's in them wasn't known.
        val opened = HashSet<String>()
        val seen = HashSet<String>(index.size * 2)
        val changes = ArrayList<Change>()
        var touched = first

        fun found(
            path: String,
            stamp: String,
            mtime: Long,
            hold: () -> Held?,
        ) {
            seen += path
            val old = index[path]
            if (old != null && old.stamp.isNotEmpty() && old.stamp == stamp) return
            val from = System.nanoTime()
            val held = hold().also { reading += System.nanoTime() - from } ?: return
            val sure = if (mtime < began - SAME_MOMENT_MS) stamp else ""
            if (old != null && held.same(old.held) && old.stamp == sure) return
            val kinds = old?.held?.kind to held.kind
            if (kinds == 'd' to 'p') opened += path
            val same = held.same(old?.held) || held.kind == 'x' || old?.held?.kind == 'x' || kinds == 'd' to 'p' || kinds == 'p' to 'd' || old == null && opened.any { path.startsWith("$it/") }
            if (!first && !same && unknown.none { path.startsWith("$it/") }) changes += Change(path, old?.held, held)
            index[path] = Entry(sure, held)
            touched = true
        }
        val walks =
            roots().mapNotNull { (guest, host) ->
                // Not there now is not the same as emptied.
                if (!host.isDirectory) index.keys.filterTo(seen) { it.startsWith("$guest/") }
                if (host.isDirectory) Walk(host.toPath(), guest, places.toSet(), top = true, inRepo = false).also(walkers::execute) else null
            }
        for (walk in walks) for (it in walk.join()) found(it.path, it.stamp, it.mtime, it.hold)
        val slowest = walks.maxByOrNull { it.took }?.let { "${it.guest} ${it.took}" }
        for (path in index.keys.filter { it !in seen }) {
            val held = index.getValue(path).held
            if (held.kind != 'x' && !outside(path)) changes += Change(path, held, null)
            touched = true
        }
        index.keys.retainAll(seen)
        val walked = System.currentTimeMillis()
        val known = begins?.takeIf { inTime() }
        if (changes.isNotEmpty() || known != null) {
            val look = Look(began, tags, known, changes)
            log += look
            logFile.appendText(write(look))
        }
        ready()
        val logged = System.currentTimeMillis()
        if (touched) writeAtomically(indexFile, index.entries.joinToString("\n") { (path, e) -> path + "\t" + e.stamp + "\t" + e.held }.toByteArray())
        // After the index, or its old files would be new ones to the next launcher.
        if (watched != places.toSet()) runCatching { placesFile.writeText(places.joinToString("\n")) }
        val done = System.currentTimeMillis()
        if (done - asked >= ChatTimes.LONG_MS) {
            ChatTimes.keep(
                "files ${done - asked} ms${if (begins != null) ", the message waited ${logged - asked}" else ""}: queue ${turn - asked}, load ${began - turn}, walk ${walked - began - reading / 1_000_000} ($slowest), " +
                    "read ${reading / 1_000_000}, log ${logged - walked}, index ${done - logged}; ${changes.size} of ${index.size} changed",
            )
        }
        tidy()
        return changes.size
    }

    /** Something the walk came by; [hold] reads it, when it's not as it was. */
    private class Found(
        val path: String,
        val stamp: String,
        val mtime: Long,
        val hold: () -> Held?,
    )

    /**
     * What's in [folder], each folder before what it holds. A message waits for this, and nearly all of it is waiting for
     * the disk, so folders are looked at side by side.
     */
    private inner class Walk(
        private val folder: Path,
        val guest: String,
        private val mounts: Set<String>,
        private val top: Boolean,
        private val inRepo: Boolean,
    ) : RecursiveTask<List<Found>>() {
        private val began = System.currentTimeMillis()

        /** Of a place's, in ms. */
        @Volatile var took = 0L
            private set

        override fun compute(): List<Found> = walk().also { took = System.currentTimeMillis() - began }

        private fun walk(): List<Found> {
            val out = ArrayList<Found>()
            // Where another of them is mounted in Linux.
            if (!top && (ignored(guest) || guest in mounts)) return out
            if (!top && madeAgain(folder, guest)) return out.apply { add(Found(guest, "d", 0) { Held('d', 0, 0, "") }) }
            val names = runCatching { if (guest.startsWith(PHONE)) onPhone(folder) else inside(folder) }.getOrNull() ?: return out
            if (!top) out += Found(guest, "p", 0) { Held('p', 0, 0, "") }
            val repo = inRepo || !top && names.any { it.fileName.toString() == ".git" }
            val deeper = ArrayList<Walk>()
            for (one in names) {
                val path = guest + "/" + one.fileName
                val attrs = runCatching { Files.readAttributes(one, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS) }.getOrNull() ?: continue
                if (attrs.isDirectory) deeper += Walk(one, path, mounts, false, repo) else file(one, path, attrs, repo)?.let(out::add)
            }
            invokeAll(deeper)
            for (walk in deeper) out += walk.rawResult
            return out
        }

        private fun file(
            file: Path,
            path: String,
            attrs: BasicFileAttributes,
            repo: Boolean,
        ): Found? {
            if (ignored(path) || path.any { it < ' ' }) return null
            var about = attrs
            if (attrs.isSymbolicLink) {
                val target = runCatching { Files.readSymbolicLink(file).toString() }.getOrNull() ?: return null
                val mtime = attrs.lastModifiedTime().toMillis()
                // proot makes hard links of these.
                if ("/l2s/" !in target && !target.substringAfterLast('/').startsWith(".l2s.")) return Found(path, "l" + mtime + "/" + attrs.fileKey().hashCode(), mtime) { Held('l', 0, 0, target) }
                about = runCatching { Files.readAttributes(file, BasicFileAttributes::class.java) }.getOrNull() ?: return null
            }
            if (!about.isRegularFile) return null
            val mtime = about.lastModifiedTime().toMillis()
            val limit = if (repo && "/.git/" !in path) REPO_BYTES else MAX_BYTES
            return Found(path, "${about.size()}/$mtime/${about.fileKey().hashCode()}", mtime) {
                // The phone takes its time to tell, so it's asked once for each.
                if (guest.startsWith(PHONE) && !Files.isWritable(file)) Held('x', 0, 0, "") else hold(file, about.size(), mtime, limit)
            }
        }
    }

    private fun inside(folder: Path): List<Path> = Files.newDirectoryStream(folder).use { it.toList() }

    private class Listed(
        val changed: Long,
        val names: List<Path>,
    )

    private val listed = ConcurrentHashMap<Path, Listed>()

    /** Android puts the list together anew each time, for longer than all else here takes: it's the same until the folder changes. */
    private fun onPhone(folder: Path): List<Path> {
        val changed = Files.getLastModifiedTime(folder).toMillis()
        listed[folder]?.let { if (it.changed == changed) return it.names }
        val names = inside(folder)
        if (changed < System.currentTimeMillis() - SAME_MOMENT_MS) listed[folder] = Listed(changed, names) else listed.remove(folder)
        return names
    }

    /** Its threads go when there's nothing to do for a while. */
    private val walkers by lazy { ForkJoinPool(WALKERS) }

    private fun hold(
        file: Path,
        size: Long,
        mtime: Long,
        limit: Long,
    ): Held? {
        val mode = runCatching { Files.getPosixFilePermissions(file).sumOf { 1 shl (8 - it.ordinal) } }.getOrDefault(420)
        if (size > limit || dir.usableSpace < KEEP_FREE) return Held('b', mode, size, mtime.toString())
        val bytes = runCatching { Files.readAllBytes(file) }.getOrNull() ?: return null
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        val blob = blob(hash)
        if (!blob.isFile) {
            blob.parentFile!!.mkdirs()
            val tmp = File(dir, "tmp")
            DeflaterOutputStream(tmp.outputStream()).use { it.write(bytes) }
            if (!tmp.renameTo(blob)) return null
        }
        return Held('f', mode, bytes.size.toLong(), hash)
    }

    private fun blob(hash: String) = File(blobs, hash.take(2) + "/" + hash.drop(2))

    @WorkerThread
    private fun undone(messages: Set<String>): List<Pair<ChatUndone, Change>> {
        val before = LinkedHashMap<String, Held?>()
        val later = HashSet<String>()
        val shared = HashSet<String>()
        for (look in log) {
            val ours = look.tags.any { it in messages }
            for (c in look.changes) {
                if (ours) {
                    if (c.path !in before) before[c.path] = c.before
                    if (look.tags.any { it !in messages }) shared += c.path
                } else if (c.path in before && look.tags.none { it.startsWith(BACK) }) {
                    later += c.path
                }
            }
        }
        return before.mapNotNull { (path, then) ->
            val now = index[path]?.held
            if (then == null && now == null || then != null && then.same(now) || now == null && outside(path) || foreign(path)) return@mapNotNull null
            val what = if (then == null) ChatUndone.What.Created else if (now == null) ChatUndone.What.Deleted else ChatUndone.What.Changed
            val lost = then != null && (if (then.kind == 'f') !blob(then.text).isFile else then.kind != 'l' && then.kind != 'p' && aside(path) == null)
            ChatUndone(path, what, path in later, path in shared, lost) to Change(path, then, now)
        }
    }

    /** A screenshot, say: Linux sees pictures of other apps, but they can't be Claude's doing, as it can't touch them. */
    private fun foreign(path: String) = path.startsWith(PHONE) && host(path)?.let { it.isFile && !it.canWrite() } == true

    private fun aside(path: String) = asides.listFiles().orEmpty().sortedByDescending { it.lastModified() }.map { File(it, path) }.firstOrNull { it.exists() }

    private fun host(path: String): File? = roots().filter { path.startsWith(it.first + "/") }.maxByOrNull { it.first.length }?.let { (guest, host) -> File(host, path.removePrefix("$guest/")) }

    @WorkerThread
    private fun putBack(
        messages: Set<String>,
        paths: Set<String>,
        token: String,
    ): Int {
        val undone = undone(messages)
        val (made, all) = undone.filter { (it, c) -> !it.lost && (it.path in paths || folder(c)) }.map { it.second }.partition(::folder)
        if (all.isEmpty()) return 0
        // One file takes along only the folders it's in.
        val whole = undone.all { (it, c) -> it.lost || it.path in paths || folder(c) }
        val folders = if (whole) made else made.filter { f -> all.any { it.path.startsWith(f.path + "/") } }
        for (c in folders) if (c.before != null) host(c.path)?.mkdirs()
        var count = 0
        // What was made since goes first: a folder may stand where a file was.
        for (c in all.sortedBy { it.before != null }) {
            val file = host(c.path) ?: continue
            runCatching {
                val now = c.after
                val then = c.before
                if (now != null && (now.kind == 'b' || now.kind == 'd')) {
                    val to = File(File(asides, token), c.path)
                    to.parentFile!!.mkdirs()
                    if (!file.renameTo(to)) error("can't set it aside")
                } else if (then == null) {
                    Files.deleteIfExists(file.toPath())
                }
                if (then != null) write(file, then, c.path)
                count++
            }.onFailure { Log.w(TAG, "can't put back ${c.path}", it) }
        }
        // Those made since, if nothing's left in them; a repository that stays needs its empty ones.
        for (c in folders.sortedByDescending { it.path.length }) if (c.before == null && ("/.git/" !in c.path || all.any { it.path.startsWith(c.path.substringBefore("/.git/") + "/.git/") })) host(c.path)?.delete()
        return count
    }

    /** Only a folder, which goes along with what's in it. */
    private fun folder(c: Change) = (c.before ?: c.after)?.kind == 'p' && (c.after == null || c.before == null)

    private fun write(
        file: File,
        then: Held,
        path: String,
    ) {
        if (Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)) file.delete()
        file.parentFile!!.mkdirs()
        when (then.kind) {
            'p' -> {
                Files.deleteIfExists(file.toPath())
                file.mkdirs()
            }
            'l' -> {
                Files.deleteIfExists(file.toPath())
                Files.createSymbolicLink(file.toPath(), File(then.text).toPath())
            }
            'f' -> {
                val tmp = File(file.parentFile, ".${file.name}.back")
                InflaterInputStream(blob(then.text).inputStream()).use { from -> tmp.outputStream().use { from.copyTo(it) } }
                runCatching { Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermission.entries.filterTo(HashSet()) { then.mode and (1 shl (8 - it.ordinal)) != 0 }) }
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    error("can't write it")
                }
            }
            else -> if (!aside(path)!!.renameTo(file)) error("can't take it back")
        }
    }

    private var tidied = 0L

    private fun tidy() {
        val now = System.currentTimeMillis()
        if (now - tidied < DAY_MS) return
        tidied = now
        if (log.removeAll { now - it.at > KEEP_DAYS * DAY_MS }) writeAtomically(logFile, log.joinToString("") { write(it) }.toByteArray())
        for (f in asides.listFiles().orEmpty()) if (now - f.lastModified() > ASIDE_DAYS * DAY_MS) f.deleteRecursively()
        val wanted = HashSet<String>()
        for (e in index.values) if (e.held.kind == 'f') wanted += e.held.text
        for (look in log) for (c in look.changes) for (h in listOfNotNull(c.before, c.after)) if (h.kind == 'f') wanted += h.text
        for (part in blobs.listFiles().orEmpty()) for (f in part.listFiles().orEmpty()) if (part.name + f.name !in wanted) f.delete()
    }

    internal companion object {
        const val BACK = "back:"
        private const val OTHERS = "others"
        private const val PHONE = "/sdcard"

        private const val WAIT_MS = 4_000L
        private const val WALKERS = 8
        private const val AHEAD_MS = 15_000L
        private const val SAME_MOMENT_MS = 2_000L
        private const val DAY_MS = 24 * 3_600_000L
        private const val KEEP_DAYS = 14
        private const val ASIDE_DAYS = 3

        private const val DIFF_BYTES = 400L * 1024
        private const val MAX_BYTES = 8L * 1024 * 1024

        /** Big files in a repository are pictures and the like, which git has. */
        private const val REPO_BYTES = 256L * 1024
        private const val KEEP_FREE = 400L * 1024 * 1024

        /** Programs' own business, and what Claude Code writes all the time. */
        private val OWN =
            setOf(
                "/root/.cache", "/root/.local/state", "/root/.local/share/mise", "/root/.local/share/uv", "/root/.local/share/omarchy", "/root/.local/share/Trash", "/root/.claude.json",
                "/root/.bash_history", "/root/.codex", "/root/.npm", "/root/.gradle", "/root/Downloads/chat", "/etc/ld.so.cache", "/etc/resolv.conf", "/etc/pacman.d/gnupg", "/etc/ssl", "/etc/ca-certificates",
                // Pictures of widgets, drawn anew each time.
                "/root/.config/omalauncher/widgets/.check", "/root/.config/omalauncher/widgets/.preview",
            )

        /** Of ~/.claude. */
        private val CLAUDE = setOf("CLAUDE.md", "settings.json", "settings.local.json", "skills", "commands", "agents", "rules", "output-styles", "projects")

        private val MADE_AGAIN = setOf("node_modules", "__pycache__", ".venv", "venv", ".gradle", ".cache", ".npm", ".cargo", ".rustup", ".m2", ".bun", ".tmp")
        private val BUILT_BY = listOf("build.gradle", "build.gradle.kts", "Cargo.toml", "pom.xml", "package.json", "CMakeLists.txt")

        fun ignored(path: String): Boolean {
            if (path in OWN) return true
            if (path.startsWith("/root/.claude/")) {
                val parts = path.removePrefix("/root/.claude/").split('/')
                return parts[0] !in CLAUDE || parts[0] == "projects" && parts.size > 2 && parts[2] != "memory"
            }
            // Android's and other apps' own.
            if (path.startsWith("/sdcard/Pictures/.")) return true
            val git = path.substringAfter("/.git/", "")
            // What was pushed stays pushed, and git's own log is the way back from all this.
            return git.isNotEmpty() && (git == "logs" || git.startsWith("refs/remotes") || git.endsWith(".lock") || git == "FETCH_HEAD" || git == "lfs" || git.endsWith("/logs"))
        }

        private fun madeAgain(
            folder: Path,
            path: String,
        ): Boolean {
            val name = path.substringAfterLast('/')
            return name in MADE_AGAIN || path.endsWith("/.git/objects") || File(folder.toFile(), "pyvenv.cfg").isFile || (name == "build" || name == "target" || name == "dist") && BUILT_BY.any { File(folder.parent.toFile(), it).isFile }
        }

        /** Files of a repository's .git are one line: the commits. */
        fun grouped(files: List<ChatUndone>): List<Pair<ChatUndone, List<String>>> {
            val (git, plain) = files.partition { "/.git/" in it.path }
            val rows = plain.map { it to listOf(it.path) }
            return rows +
                git.groupBy { it.path.substringBefore("/.git/") }.mapNotNull { (repo, parts) ->
                    // git rewrites the rest of it when it's only asked something.
                    if (parts.none { it.path.substringAfter("/.git/").let { p -> p == "HEAD" || p == "packed-refs" || p.startsWith("refs/") } }) return@mapNotNull null
                    // Made since, and gone whole with the rest.
                    val what = if (parts.any { it.path.endsWith("/.git/HEAD") && it.what == ChatUndone.What.Created }) ChatUndone.What.Created else ChatUndone.What.Commits
                    ChatUndone(if (what == ChatUndone.What.Created) "$repo/.git" else repo, what, parts.any { it.later && "/refs/" in it.path }, parts.any { it.shared }, parts.any { it.lost }) to parts.map { it.path }
                }
        }
    }
}
