package dev.omalauncher.apps

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import dev.omalauncher.ChatActivity
import dev.omalauncher.R

/**
 * Fork: a widget names an app its author has, and another phone may not. Then what that phone has for the same opens, as
 * Android knows it; with nothing for it either, that's said. A tap that does nothing looks broken.
 */
internal object StandIn {
    fun open(
        context: Context,
        wanted: String,
    ) {
        for (intent in of(context, wanted.substringBefore('/'))) if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        Toast.makeText(context, R.string.stand_in_none, Toast.LENGTH_SHORT).show()
    }

    private fun main(category: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)

    private fun installed(
        context: Context,
        vararg packages: String,
    ) = packages.mapNotNull { context.packageManager.getLaunchIntentForPackage(it) }

    private fun web(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))

    /** Those to try, in order. */
    fun of(
        context: Context,
        wanted: String,
    ): List<Intent> =
        when (wanted) {
            "com.google.android.calendar" -> listOf(main(Intent.CATEGORY_APP_CALENDAR))
            "com.google.android.apps.weather" ->
                installed(context, "com.sec.android.daemonapp", "com.miui.weather2") +
                    listOf(main("android.intent.category.APP_WEATHER"), Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, context.getString(R.string.stand_in_weather)), web("https://www.google.com/search?q=" + Uri.encode(context.getString(R.string.stand_in_weather))))
            "com.spotify.music" -> listOf(main(Intent.CATEGORY_APP_MUSIC), Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, ""))
            "droom.sleepIfUCan", "com.google.android.deskclock" -> listOf(Intent(AlarmClock.ACTION_SHOW_ALARMS), Intent(AlarmClock.ACTION_SET_ALARM))
            // Screen time: the phone's own, which has no name of its own among Android's.
            "com.burockgames.timeclocker" -> installed(context, "com.google.android.apps.wellbeing") + listOf(Intent("com.samsung.android.forest.launch"), Intent("com.google.android.apps.wellbeing.action.LAUNCH"), Intent(Settings.ACTION_SETTINGS))
            "com.google.android.apps.fitness" -> installed(context, "com.sec.android.app.shealth", "com.mi.health", "com.xiaomi.wearable", "com.huawei.health", "com.fitbit.FitbitMobile") + listOf(Intent("android.health.connect.action.HEALTH_HOME_SETTINGS"), Intent("androidx.health.ACTION_HEALTH_CONNECT_SETTINGS"))
            "com.android.chrome" -> listOf(main(Intent.CATEGORY_APP_BROWSER))
            "com.google.android.apps.photos" -> listOf(main(Intent.CATEGORY_APP_GALLERY))
            "com.google.android.gm" -> listOf(main(Intent.CATEGORY_APP_EMAIL))
            "com.google.android.apps.maps" -> listOf(main(Intent.CATEGORY_APP_MAPS))
            "com.google.android.apps.messaging" -> listOf(main(Intent.CATEGORY_APP_MESSAGING))
            "com.google.android.dialer" -> listOf(Intent(Intent.ACTION_DIAL))
            "com.google.android.youtube" -> listOf(web("https://m.youtube.com"))
            "com.anthropic.claude" -> listOf(Intent(context, ChatActivity::class.java))
            else -> emptyList()
        }
}
