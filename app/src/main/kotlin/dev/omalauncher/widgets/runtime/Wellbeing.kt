package dev.omalauncher.widgets.runtime

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume

/**
 * Fork: `android.wellbeing`, today's screen time (as Digital Wellbeing and StayFree count it, from Android's usage
 * stats) and steps (from Health Connect, which the phone, Fit and watches write to).
 */
class Wellbeing(
    private val context: Context,
) {
    /** Asks for the steps permission; set by the activity, as the other asks are. */
    var ask: ((granted: (Boolean) -> Unit) -> Unit)? = null

    private val usage = context.getSystemService(UsageStatsManager::class.java)

    fun usageGranted(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = runCatching { ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) }.getOrDefault(AppOpsManager.MODE_ERRORED)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun stepsGranted(): Boolean = Build.VERSION.SDK_INT >= 34 && context.checkSelfPermission(STEPS) == PackageManager.PERMISSION_GRANTED

    private fun midnight(): Long = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Seconds apps were in the foreground since midnight, home screens left out, as Digital Wellbeing does. */
    private fun screenTime(): Long? {
        if (!usageGranted() || usage == null) return null
        val now = System.currentTimeMillis()
        val events = runCatching { usage.queryEvents(midnight(), now) }.getOrNull() ?: return null
        val homes =
            context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }.toSet() +
                context.packageName
        val since = HashMap<String, Long>()
        var total = 0L
        val e = UsageEvents.Event()

        fun stop(
            pkg: String,
            at: Long,
        ) {
            since.remove(pkg)?.let { total += at - it }
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> if (pkg !in homes && pkg !in since) since[pkg] = e.timeStamp
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> stop(pkg, e.timeStamp)
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> for (p in since.keys.toList()) stop(p, e.timeStamp)
            }
        }
        for (p in since.keys.toList()) stop(p, now)
        return total / 1000
    }

    private class Steps(
        val count: Long,
        val from: Set<String>,
    )

    /**
     * The app whose steps are the ones to show, named by ~/.config/omalauncher/steps: where several write them, Health
     * Connect's total is more than any of them counted. Without it, that total.
     */
    private fun source(): String? =
        runCatching { File(context.filesDir, "arch/root/.config/omalauncher/steps").readLines() }
            .getOrNull()
            ?.map { it.substringBefore('#').trim() }
            ?.firstOrNull { it.isNotEmpty() }

    /** Steps of one day, today's so far, and the apps they're from; null when Health Connect doesn't say, as it may not while the launcher is in the background. */
    private suspend fun steps(
        day: LocalDate,
        source: String?,
    ): Steps? {
        if (Build.VERSION.SDK_INT < 34 || !stepsGranted()) return null
        val hc = context.getSystemService(android.health.connect.HealthConnectManager::class.java) ?: return null
        val range =
            android.health.connect.TimeInstantRangeFilter.Builder()
                .setStartTime(day.atStartOfDay(ZoneId.systemDefault()).toInstant())
                .setEndTime(minOf(java.time.Instant.now(), day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()))
                .build()
        val request =
            android.health.connect.AggregateRecordsRequest.Builder<Long>(range)
                .addAggregationType(android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL)
                .apply {
                    if (source != null) addDataOriginsFilter(android.health.connect.datatypes.DataOrigin.Builder().setPackageName(source).build())
                }.build()
        return suspendCancellableCoroutine { cont ->
            runCatching {
                hc.aggregate(
                    request,
                    { it.run() },
                    object : android.os.OutcomeReceiver<android.health.connect.AggregateRecordsResponse<Long>, android.health.connect.HealthConnectException> {
                        override fun onResult(result: android.health.connect.AggregateRecordsResponse<Long>) {
                            val type = android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL
                            val from = result.getDataOrigins(type).mapNotNull { it.packageName }.toSet()
                            if (cont.isActive) cont.resume(Steps(result.get(type) ?: 0L, from))
                        }

                        override fun onError(error: android.health.connect.HealthConnectException) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    /** The last [days] days, today last: [{date, steps, total, sources: {package: steps}}]; null when Health Connect doesn't say. */
    suspend fun walked(days: Int): Value? {
        val today = LocalDate.now()
        val source = source()
        return Lst(
            (days - 1 downTo 0).map { ago ->
                val day = today.minusDays(ago.toLong())
                val all = steps(day, null) ?: return null
                val each = (all.from + listOfNotNull(source)).associateWith { (steps(day, it) ?: return null).count }
                val count = if (source == null) all.count else each.getValue(source)
                Obj(
                    mapOf(
                        "date" to Str(day.toString()),
                        "steps" to Num(count.toDouble()),
                        "total" to Num(all.count.toDouble()),
                        "sources" to Obj(each.mapValues { Num(it.value.toDouble()) }),
                    ),
                )
            },
        )
    }

    private suspend fun read(): Value {
        val time = screenTime()
        val walked = steps(LocalDate.now(), source())?.count
        return Obj(
            mapOf(
                "usage" to bool(usageGranted()),
                "screenTime" to (time?.let { Num(it.toDouble()) } ?: Null),
                "stepsGranted" to bool(stepsGranted()),
                "stepsAvailable" to bool(Build.VERSION.SDK_INT >= 34),
                "steps" to (walked?.let { Num(it.toDouble()) } ?: Null),
            ),
        )
    }

    fun value(): Value = Obj(mapOf("usage" to bool(usageGranted()), "stepsGranted" to bool(stepsGranted()), "screenTime" to Null, "steps" to Null))

    /** Read again each minute while a widget shows it. */
    fun updates(): Flow<Value> =
        flow {
            while (true) {
                emit(read())
                delay(60_000)
            }
        }.flowOn(Dispatchers.IO)

    /** `wellbeing("usage")` opens the usage access setting, `wellbeing("steps")` asks for steps. */
    fun control(arg: String) {
        when (arg) {
            "usage" -> {
                val exact = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(exact) }.isFailure) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            "steps" -> if (!stepsGranted()) ask?.invoke { }
        }
    }

    companion object {
        const val STEPS = "android.permission.health.READ_STEPS"
    }
}
