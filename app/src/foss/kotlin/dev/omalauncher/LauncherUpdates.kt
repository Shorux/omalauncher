package dev.omalauncher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.net.httpGet
import dev.omalauncher.system.installerOf
import dev.omalauncher.system.openUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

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

    var step by mutableStateOf<UpdateStep?>(null)
        private set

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

    fun check(force: Boolean = false) {
        if (fromFdroid || checking || job?.isActive == true) return
        if (!force && System.currentTimeMillis() - checkedAt < CHECK_EVERY) return
        checking = true
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { String(httpGet(RELEASES)) }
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
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun start(launcher: ActivityResultLauncher<IntentSenderRequest>) = openPage()

    private fun openPage() {
        val page = page ?: return
        if (!context.openUrl(page)) Log.w(TAG, "no app opens $page")
    }

    /** Downloads and installs the newer version; a release without an APK opens in the browser. */
    fun update() {
        if (job?.isActive == true) return
        val apk = apk ?: return openPage()
        if (!install.allowed()) {
            step = UpdateStep.Permission
            return
        }
        hurry = false
        step = UpdateStep.Downloading(0f)
        job =
            scope.launch {
                var session: Int? = null
                try {
                    val id = install.download(apk) { p -> scope.launch { if (step is UpdateStep.Downloading) step = UpdateStep.Downloading(p) } }
                    session = id
                    while (!hurry && withContext(Dispatchers.IO) { working() }) {
                        if (!hurry) step = UpdateStep.Waiting
                        delay(WAIT_MS)
                    }
                    step = UpdateStep.Installing
                    val why =
                        install.commit(id) { intent ->
                            step = UpdateStep.Confirm(intent)
                            confirm()
                        }
                    step = why?.let { UpdateStep.Failed(it) }
                } catch (e: CancellationException) {
                    session?.let { install.abandon(it) }
                    step = null
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "installing ${apk.url} failed", e)
                    session?.let { install.abandon(it) }
                    step = UpdateStep.Failed(e.message ?: e.javaClass.simpleName)
                }
            }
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
        const val CHECK_EVERY = 5 * 60_000L
        const val WAIT_MS = 2_000L

        val FDROID_CLIENTS = setOf("org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify", "com.machiav3lli.fdroid")

        private val TAG_VERSION = Regex("""v(\d+(?:\.\d+)*)""")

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
