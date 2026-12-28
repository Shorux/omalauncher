package dev.omalauncher

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.net.httpGet
import dev.omalauncher.net.openHttp
import dev.omalauncher.system.ForkNews
import dev.omalauncher.system.installerOf
import dev.omalauncher.system.openUrl
import dev.omalauncher.system.registerNotExported
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Fork: how far an update the launcher installs itself has come. */
sealed interface UpdateStep {
    /** Android lets the launcher install nothing yet. */
    data object Permission : UpdateStep

    data class Downloading(
        val progress: Float,
    ) : UpdateStep

    /** Downloaded; the update ends every Linux program, so it waits until Claude and other updates are done. */
    data object Waiting : UpdateStep

    data object Installing : UpdateStep

    data class Confirm(
        val intent: Intent,
    ) : UpdateStep

    data class Failed(
        val why: String,
    ) : UpdateStep
}

/** An install an F-Droid client made never asks GitHub: F-Droid ships each release some days later and updates it itself. */
class LauncherUpdates(
    private val context: Context,
    private val working: () -> Boolean,
) {
    private val fromFdroid = installerOf(context) in FDROID_CLIENTS
    private val scope = MainScope()
    private var checkedAt = 0L

    private var page: String? = null

    // Fork: installs what it finds, see ApkInstall.
    private val install = ApkInstall(context)
    private var apk: Apk? = null
    private var job: Job? = null
    private var hurry = false

    private val notice = UpdateNotice(context)
    private var watching = false

    // Fork: it updates itself when the phone is free (FORK.md «Автообновление»): the screen off a while, Claude not at work,
    // a connection of any kind, the battery not low, no call. It downloads meanwhile, without a word.
    private val prefs = LauncherData.prefs(context)

    /** The user's: on by default. */
    var auto by mutableStateOf(prefs.getBoolean(AUTO, true))
        private set

    fun auto(on: Boolean) {
        auto = on
        prefs.edit { putBoolean(AUTO, on) }
    }

    /** Downloaded by itself, it waits for the phone to be free, not only for Claude. */
    var waitsForFree by mutableStateOf(false)
        private set

    /** When the screen went off; 0 while it's on. */
    internal var offSince = 0L

    private val shownStep = mutableStateOf<UpdateStep?>(null)
    var step: UpdateStep?
        get() = shownStep.value
        private set(value) {
            shownStep.value = value
            notice.follow(value, version.orEmpty())
        }

    var unreachable by mutableStateOf(false)
        private set

    var checked by mutableStateOf(false)
        private set

    val installs = !fromFdroid

    var available by mutableStateOf(false)
        private set

    var checking by mutableStateOf(false)
        private set

    val failed = false

    var version by mutableStateOf<String?>(null)
        private set

    /** Looks for new builds now and then while the phone is in use, and tells of one in a notification. */
    fun watch(news: ForkNews) {
        if (!installs || watching) return
        watching = true
        if (job?.isActive != true) notice.restarted()
        // Said once, quietly, in a notification of its own that opens what's new; without anything new, only when it updated itself.
        val byItself = prefs.getString(AUTO_INSTALLING, null)
        if (byItself != null) prefs.edit { remove(AUTO_INSTALLING) }
        val alone = byItself == BuildConfig.VERSION_NAME
        if (alone || (news.updated && news.unseen)) notice.updated(BuildConfig.VERSION_NAME, alone, if (news.unseen) news.fresh.map { it.title } else emptyList())
        if (!context.getSystemService(PowerManager::class.java).isInteractive) offSince = System.currentTimeMillis()
        context.registerNotExported(IntentFilter(Intent.ACTION_SCREEN_OFF)) {
            offSince = System.currentTimeMillis()
            scope.launch {
                delay(FREE_AFTER_MS + 5_000L)
                tryAuto()
            }
        }
        context.registerNotExported(IntentFilter(Intent.ACTION_SCREEN_ON)) {
            offSince = 0L
            scope.launch {
                // The network comes back a moment after the screen.
                delay(SCREEN_ON_WAIT_MS)
                checkQuietly()
            }
        }
        scope.launch {
            delay(FIRST_WATCH_MS)
            while (true) {
                checkQuietly()
                tryAuto()
                delay(WATCH_EVERY)
            }
        }
    }

    private fun checkQuietly() {
        val power = context.getSystemService(PowerManager::class.java)
        if (!power.isInteractive || power.isPowerSaveMode) return
        // Fork: updating itself, it doesn't call the user for a new build: it gets it ready.
        if (auto && installs && install.allowed()) return tryAuto()
        // A little less than the loop's pause, or every other round would come too early.
        if (System.currentTimeMillis() - checkedAt < WATCH_EVERY - 60_000L) return
        lookNow()
    }

    /**
     * Why the phone isn't free for the update to end the launcher and Linux now, or null when it is. In the user's eyes it
     * mustn't happen: the screen is off for a while, and no call, Claude or download of the user's is cut off by it.
     */
    internal fun busyWith(): String? {
        val power = context.getSystemService(PowerManager::class.java)
        val now = System.currentTimeMillis()
        if (power.isInteractive || offSince == 0L) return "in use"
        if (now - offSince < FREE_AFTER_MS) return "just put away"
        val net = context.getSystemService(ConnectivityManager::class.java)
        val caps = net.activeNetwork?.let(net::getNetworkCapabilities)
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return "offline"
        val battery = context.getSystemService(BatteryManager::class.java)
        if (!battery.isCharging && (power.isPowerSaveMode || battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0 until LOW_BATTERY)) return "battery"
        val mode = context.getSystemService(AudioManager::class.java).mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE) return "call"
        if (working()) return "working"
        return null
    }

    /** A newer build, found now or before, is downloaded now and installed once the phone is free. */
    private fun tryAuto() {
        if (!auto || !installs || job?.isActive == true || step != null || checking || !install.allowed()) return
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (net.activeNetwork == null) return
        val gaveUp = { v: String? -> v != null && prefs.getInt(AUTO_TRIES + v, 0) >= AUTO_MAX_TRIES }
        if (apk != null && !gaveUp(version)) return update(auto = true)
        if (System.currentTimeMillis() - checkedAt < CHECK_EVERY) return
        look(force = true) {
            if (apk != null && !gaveUp(version) && job?.isActive != true && step == null) update(auto = true)
        }
    }

    /** One that's just out is told of at once (`omalauncher update`). */
    fun lookNow(tries: Int = TRIES) {
        if (!installs) return
        look(force = true) {
            val newer = version
            when {
                // Or it would be told of hours later.
                unreachable ->
                    if (tries > 1) {
                        scope.launch {
                            delay(RETRY_MS)
                            lookNow(tries - 1)
                        }
                    }
                newer == null -> notice.cancel()
                newer != notice.told -> notice.offer(newer)
            }
        }
    }

    fun check(force: Boolean = false) {
        look(force) {
            // The settings show it.
            if (!unreachable) version?.let { notice.told = it }
        }
    }

    /** GitHub's API answers an address 60 times an hour, all who share it together; its site tells the newest release without that. */
    private fun releases(): String =
        try {
            String(httpGet(RELEASES))
        } catch (e: IOException) {
            Log.w(TAG, "GitHub's API doesn't answer, asking its site", e)
            val http = openHttp(LATEST)
            try {
                http.instanceFollowRedirects = false
                http.useCaches = false
                http.responseCode
                latestRelease(http.getHeaderField("Location").orEmpty()) ?: throw e
            } finally {
                http.disconnect()
            }
        }

    private fun look(
        force: Boolean,
        done: () -> Unit,
    ) {
        if (fromFdroid || checking || job?.isActive == true) return
        if (!force && System.currentTimeMillis() - checkedAt < CHECK_EVERY) return
        checking = true
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { releases() }
                val newer = newerRelease(json, BuildConfig.VERSION_NAME)
                page = newer?.second
                version = newer?.first
                apk = newer?.let { ApkInstall.apkOf(json, it.first) }
                available = newer != null
                checkedAt = System.currentTimeMillis()
                checked = true
                unreachable = false
            } catch (e: Exception) {
                unreachable = true
                Log.w(TAG, "checking GitHub for a release failed", e)
            } finally {
                checking = false
            }
            done()
        }
    }

    /** The notification's button; Android may have ended the launcher since it was shown. */
    fun updateFromNotice() {
        notice.following = true
        if (apk != null) return update()
        look(force = true) {
            when {
                apk != null -> update()
                unreachable -> step = UpdateStep.Failed(context.getString(R.string.fork_update_no_github))
                else -> step = null
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun start(launcher: ActivityResultLauncher<IntentSenderRequest>) = openPage()

    private fun openPage() {
        val page = page ?: return
        if (!context.openUrl(page)) Log.w(TAG, "no app opens $page")
    }

    /**
     * Downloads and installs the newer version; a release without an APK opens in the browser. [auto]: of itself, without a
     * word, installed only once the phone is free; what goes wrong is tried again later, a few times, then offered as before.
     */
    fun update(auto: Boolean = false) {
        if (job?.isActive == true) return
        val apk = apk ?: return openPage()
        if (!install.allowed()) {
            step = UpdateStep.Permission
            return
        }
        hurry = false
        if (!notice.following) notice.cancel()
        step = UpdateStep.Downloading(0f)
        job =
            scope.launch {
                var session: Int? = null
                try {
                    val id = install.download(apk) { p -> scope.launch { if (step is UpdateStep.Downloading) step = UpdateStep.Downloading(p) } }
                    session = id
                    waitsForFree = auto
                    while (!hurry && withContext(Dispatchers.IO) { if (auto) busyWith() != null else working() }) {
                        if (!hurry) step = UpdateStep.Waiting
                        delay(if (auto) AUTO_WAIT_MS else WAIT_MS)
                    }
                    waitsForFree = false
                    step = UpdateStep.Installing
                    val newer = version.orEmpty()
                    if (auto) prefs.edit { putString(AUTO_INSTALLING, newer) }
                    val why =
                        install.commit(id) { intent ->
                            step = UpdateStep.Confirm(intent)
                            // Android wants the user's word after all: asked in a notification, not over whatever is on the screen.
                            if (auto) {
                                prefs.edit { putInt(AUTO_TRIES + newer, AUTO_MAX_TRIES) }
                                notice.following = true
                                notice.follow(step, newer)
                            } else {
                                confirm()
                            }
                        }
                    if (auto) prefs.edit { remove(AUTO_INSTALLING) }
                    if (auto && why != null) failedAuto(newer, why) else step = why?.let { UpdateStep.Failed(it) }
                } catch (e: CancellationException) {
                    session?.let { install.abandon(it) }
                    waitsForFree = false
                    step = null
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "installing ${apk.url} failed", e)
                    waitsForFree = false
                    session?.let { install.abandon(it) }
                    if (auto) failedAuto(version.orEmpty(), e.message ?: e.javaClass.simpleName) else step = UpdateStep.Failed(e.message ?: e.javaClass.simpleName)
                }
            }
    }

    /** Tried again at the next free time; after a few, it's the user's, as before. */
    private fun failedAuto(
        version: String,
        why: String,
    ) {
        val tries = prefs.getInt(AUTO_TRIES + version, 0) + 1
        prefs.edit { putInt(AUTO_TRIES + version, tries) }
        Log.w(TAG, "updating to $version by itself failed ($tries): $why")
        step = null
        if (tries >= AUTO_MAX_TRIES) notice.offer(version)
    }

    fun cancel() {
        job?.cancel()
    }

    /** Doesn't wait for Claude. */
    fun now() {
        hurry = true
        step = UpdateStep.Installing
    }

    /** Android's own question, when it wants one. */
    fun confirm() {
        val ask = (step as? UpdateStep.Confirm)?.intent ?: return
        runCatching { context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Log.w(TAG, "Android's question didn't open", it) }
    }

    fun askPermission() {
        val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(settings) }.onFailure { Log.w(TAG, "no settings for installing apps", it) }
    }

    /** Back from those settings. */
    fun resumed() {
        if (step == UpdateStep.Permission && install.allowed()) update()
    }

    @Suppress("UNUSED_PARAMETER")
    fun onResult(resultCode: Int) {}

    internal companion object {
        const val TAG = "LauncherUpdates"
        const val RELEASES = "https://api.github.com/repos/Shorux/omalauncher/releases?per_page=20"
        const val LATEST = "https://github.com/Shorux/omalauncher/releases/latest"
        const val CHECK_EVERY = 5 * 60_000L
        const val WATCH_EVERY = 15 * 60_000L
        const val FIRST_WATCH_MS = 60_000L
        const val TRIES = 4
        const val RETRY_MS = 60_000L
        const val SCREEN_ON_WAIT_MS = 5_000L
        const val WAIT_MS = 2_000L

        /** The screen off this long, the phone is free. */
        const val FREE_AFTER_MS = 3 * 60_000L
        const val AUTO_WAIT_MS = 30_000L
        const val LOW_BATTERY = 25
        const val AUTO_MAX_TRIES = 3
        const val AUTO = "update_auto"
        const val AUTO_INSTALLING = "update_auto_installing"
        const val AUTO_TRIES = "update_auto_tries:"

        val FDROID_CLIENTS = setOf("org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify", "com.machiav3lli.fdroid")

        private val TAG_VERSION = Regex("""v(\d+(?:\.\d+)*)""")

        /** The release GitHub's site sends [LATEST] on to, as its API would list it; null when it's none of the app's. */
        fun latestRelease(page: String): String? {
            val version = TAG_VERSION.matchEntire(page.substringAfter("/releases/tag/", ""))?.groupValues?.get(1) ?: return null
            // Named so by .github/workflows/fork.yml.
            val name = "omalauncher-plus-$version.apk"
            val asset = JSONObject().put("name", name).put("browser_download_url", "${page.replace("/releases/tag/", "/releases/download/")}/$name")
            return JSONArray().put(JSONObject().put("tag_name", "v$version").put("html_url", page).put("assets", JSONArray().put(asset))).toString()
        }

        /** GitHub releases also hold drafts, pre-releases and tags that aren't the app's, like mesa-zink-…; the app's are like v1.5.0. */
        fun newerRelease(
            json: String,
            current: String,
        ): Pair<String, String>? {
            val releases = JSONArray(json)
            val versions =
                (0 until releases.length()).mapNotNull { i ->
                    val r = releases.getJSONObject(i)
                    if (r.optBoolean("draft") || r.optBoolean("prerelease")) return@mapNotNull null
                    val version = TAG_VERSION.matchEntire(r.optString("tag_name"))?.groupValues?.get(1) ?: return@mapNotNull null
                    version to r.optString("html_url")
                }
            return versions.filter { compareVersions(it.first, current) > 0 }.maxWithOrNull { a, b -> compareVersions(a.first, b.first) }
        }

        fun compareVersions(
            a: String,
            b: String,
        ): Int {
            val x = a.split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }
    }
}
