package dev.omalauncher

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import dev.omalauncher.net.openHttp
import dev.omalauncher.system.registerNotExported
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.security.MessageDigest

/** Fork: a release's APK on GitHub. */
data class Apk(
    val url: String,
    val size: Long,
    val sha256: String?,
)

/**
 * Fork: the launcher installs its own releases. Android checks that the APK has the installed one's signature, and asks
 * nothing when an app updates itself (12 and newer), once the user lets it install apps.
 */
class ApkInstall(
    private val context: Context,
) {
    private val installer = context.packageManager.packageInstaller
    private var result: CompletableDeferred<String?>? = null
    private var onConfirm: ((Intent) -> Unit)? = null

    private val listening by lazy {
        context.registerNotExported(IntentFilter(ACTION)) { intent ->
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION ->
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { onConfirm?.invoke(it) }
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> result?.complete(null)
                else -> result?.complete(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status")
            }
        }
    }

    fun allowed() = context.packageManager.canRequestPackageInstalls()

    /** The session the APK is in, whole and as GitHub has it; [commit] installs it. */
    suspend fun download(
        apk: Apk,
        onProgress: (Float) -> Unit,
    ): Int =
        withContext(Dispatchers.IO) {
            // What an earlier try left, 20 MB each.
            for (old in installer.mySessions) runCatching { installer.abandonSession(old.sessionId) }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(context.packageName)
            params.setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (apk.size > 0) params.setSize(apk.size)
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    var done = 0L
                    val http = openHttp(apk.url)
                    try {
                        if (http.responseCode != 200) throw IOException("HTTP ${http.responseCode}")
                        // GitHub's site doesn't say the size beforehand, as its API does.
                        val size = if (apk.size > 0) apk.size else http.contentLengthLong
                        http.inputStream.use { from ->
                            session.openWrite("base.apk", 0, -1).use { to ->
                                val buffer = ByteArray(64 * 1024)
                                var told = 0L
                                while (true) {
                                    ensureActive()
                                    val n = from.read(buffer)
                                    if (n < 0) break
                                    to.write(buffer, 0, n)
                                    digest.update(buffer, 0, n)
                                    done += n
                                    if (size > 0 && done - told > size / 100) {
                                        told = done
                                        onProgress(done.toFloat() / size)
                                    }
                                }
                                session.fsync(to)
                            }
                        }
                    } finally {
                        http.disconnect()
                    }
                    if (apk.size > 0 && done != apk.size) throw IOException("$done of ${apk.size} bytes")
                    val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    if (apk.sha256 != null && sha256 != apk.sha256) throw IOException("SHA-256 $sha256 isn't ${apk.sha256}")
                }
            } catch (e: Throwable) {
                abandon(id)
                throw e
            }
            id
        }

    /** Returns only when nothing was installed, as the update ends this process: what went wrong, or null when the user said no. */
    suspend fun commit(
        id: Int,
        confirm: (Intent) -> Unit,
    ): String? {
        listening
        val answer = CompletableDeferred<String?>()
        result = answer
        onConfirm = confirm
        // Android writes the result into the intent.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val status = PendingIntent.getBroadcast(context, id, Intent(ACTION).setPackage(context.packageName), flags)
        try {
            withContext(Dispatchers.IO) { installer.openSession(id).use { it.commit(status.intentSender) } }
            return answer.await()
        } finally {
            result = null
            onConfirm = null
        }
    }

    fun abandon(id: Int) {
        runCatching { installer.abandonSession(id) }.onFailure { Log.w("ApkInstall", "session $id stays", it) }
    }

    companion object {
        private const val ACTION = "dev.omalauncher.APK_INSTALL"

        /** The APK of the release [version] in GitHub's list of releases. */
        fun apkOf(
            json: String,
            version: String,
        ): Apk? {
            val releases = JSONArray(json)
            val release = (0 until releases.length()).map { releases.getJSONObject(it) }.firstOrNull { it.optString("tag_name") == "v$version" }
            val assets = release?.optJSONArray("assets") ?: return null
            val asset = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            val digest = asset.optString("digest")
            return Apk(asset.getString("browser_download_url"), asset.optLong("size"), digest.removePrefix("sha256:").takeIf { digest.startsWith("sha256:") })
        }
    }
}
