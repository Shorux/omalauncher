package dev.omalauncher.widgets

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

/** Fork: a widget of another app (Android's AppWidget) placed on home's grid. */
data class AndroidWidget(
    override val key: String,
    override val page: Int,
    val id: Int,
    val cells: Pair<Int, Int>,
) : HomeItem {
    override val size get() = cells
    override val minSize get() = 1 to 1
}

/**
 * Fork: hosts other apps' widgets, as Pixel's launcher does. They're kept apart from layout.toml (which lists owl
 * widgets, apps and folders); their cells live in the layout like any tile's.
 */
class AppWidgets(
    private val context: Context,
    private val layout: WidgetLayout,
    private val giveBack: (AppWidgetHost, Int) -> Unit = AppWidgetHost::deleteAppWidgetId,
) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    val host = AppWidgetHost(context.applicationContext, HOST_ID)
    private val prefs = context.getSharedPreferences("appwidgets", Context.MODE_PRIVATE)
    val items = mutableStateListOf<AndroidWidget>()

    /** Taken off home a moment ago, with where it was in [items]: Android keeps it and its settings until [dropAside]. */
    private var aside: Pair<Int, AndroidWidget>? = null

    /** The page a picker was asked for from, while it shows. */
    var picking by mutableStateOf<Int?>(null)

    /** One app's widgets only, when the picker came from that app's menu. */
    var only by mutableStateOf<String?>(null)

    init {
        Thread { runCatching { providers() } }.start()
        runCatching {
            val array = JSONArray(prefs.getString(ITEMS, "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val id = o.getInt("id")
                items += AndroidWidget(PREFIX + id, o.optInt("page", 1), id, o.optInt("w", 2) to o.optInt("h", 2))
            }
        }
        // The launcher ended before it was given back.
        val left = prefs.getInt(ASIDE, NONE)
        if (left != NONE) {
            if (items.none { it.id == left }) discard(left)
            prefs.edit().remove(ASIDE).apply()
        }
    }

    fun onGrid(screen: Screen = layout.screen): List<HomeItem> {
        if (screen == Screen.MAIN) return items.toList()
        layout.pageStamp
        return items.map { it.copy(page = layout.page(it.key, screen) ?: screen.fromMain(it.page)) }
    }

    fun providers(): List<AppWidgetProviderInfo> {
        val users = runCatching { context.getSystemService(UserManager::class.java).userProfiles }.getOrNull().orEmpty()
        val all = if (users.isEmpty()) manager.installedProviders else users.flatMap { runCatching { manager.getInstalledProvidersForProfile(it) }.getOrNull().orEmpty() }
        return all.filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }.also { list -> withWidgets = list.map { it.provider.packageName }.toSet() }
    }

    fun allocate(): Int = host.allocateAppWidgetId()

    /** False when Android wants the user to allow this launcher to show the provider's widgets (the bind intent). */
    fun bind(
        id: Int,
        info: AppWidgetProviderInfo,
    ): Boolean = runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)

    fun bindIntent(
        id: Int,
        info: AppWidgetProviderInfo,
    ): Intent =
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)

    /** The provider's setup screen, when it has one it doesn't let skip. */
    fun configureIntent(
        id: Int,
        info: AppWidgetProviderInfo,
    ): Intent? {
        val configure = info.configure ?: return null
        if (Build.VERSION.SDK_INT >= 28 && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0) return null
        return Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).setComponent(configure).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
    }

    /** Whether the widget's setup can be opened again, as Pixel's launcher offers. */
    fun reconfigurable(id: Int): Boolean {
        val info = manager.getAppWidgetInfo(id) ?: return false
        return Build.VERSION.SDK_INT >= 28 && info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
    }

    fun reconfigure(
        activity: Activity,
        id: Int,
    ) = runCatching { host.startAppWidgetConfigureActivityForResult(activity, id, 0, RECONFIGURE, null) }

    fun add(
        id: Int,
        page: Int,
    ) {
        val info = manager.getAppWidgetInfo(id)
        items += AndroidWidget(PREFIX + id, page, id, info?.let(::cellsFor) ?: (2 to 2))
        save()
    }

    fun discard(id: Int) {
        runCatching { giveBack(host, id) }
    }

    fun remove(key: String) {
        val item = items.firstOrNull { it.key == key } ?: return
        discard(item.id)
        items.remove(item)
        save()
    }

    fun setAside(key: String) {
        dropAside()
        val i = items.indexOfFirst { it.key == key }
        if (i < 0) return
        val item = items.removeAt(i)
        aside = i to item
        prefs.edit().putInt(ASIDE, item.id).apply()
        save()
    }

    /** False when its app is gone since. */
    fun takeBack(): Boolean {
        val (i, item) = aside ?: return false
        if (manager.getAppWidgetInfo(item.id) == null) {
            dropAside()
            return false
        }
        aside = null
        items.add(i.coerceAtMost(items.size), item)
        save()
        prefs.edit().remove(ASIDE).apply()
        return true
    }

    fun dropAside() {
        val (_, item) = aside ?: return
        aside = null
        discard(item.id)
        prefs.edit().remove(ASIDE).apply()
    }

    fun labelOf(id: Int): String? = manager.getAppWidgetInfo(id)?.let { info -> runCatching { info.loadLabel(context.packageManager) }.getOrNull() }

    fun move(
        key: String,
        page: Int,
        screen: Screen = layout.screen,
    ) {
        if (screen != Screen.MAIN) {
            layout.setPage(key, page, screen)
            return
        }
        val i = items.indexOfFirst { it.key == key }
        if (i < 0) return
        items[i] = items[i].copy(page = page)
        save()
    }

    /** Off home, but not given back to Android: [put] brings them back as they were (ui/setup/HomeBefore.kt). */
    fun take(): String {
        val array = JSONArray()
        for (w in items) {
            val o = JSONObject().put("id", w.id).put("page", w.page).put("w", w.cells.first).put("h", w.cells.second)
            layout.cell(w.key, Screen.MAIN)?.let { o.put("cell", JSONArray(listOf(it.x, it.y, it.w, it.h))) }
            array.put(o)
        }
        val gone = items.map { it.key }
        items.clear()
        gone.forEach(layout::remove)
        save()
        return array.toString()
    }

    fun put(saved: String) {
        for (o in parsed(saved)) {
            val id = o.getInt("id")
            // Its app may be gone since.
            if (manager.getAppWidgetInfo(id) == null || items.any { it.id == id }) continue
            items += AndroidWidget(PREFIX + id, o.optInt("page", 1), id, o.optInt("w", 2) to o.optInt("h", 2))
            o.optJSONArray("cell")?.let { layout.set(PREFIX + id, Cell(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3)), Screen.MAIN) }
        }
        save()
        layout.save()
    }

    fun drop(saved: String) = parsed(saved).map { it.getInt("id") }.filter { id -> items.none { it.id == id } }.forEach(::discard)

    private fun parsed(saved: String) = runCatching { JSONArray(saved).let { a -> List(a.length()) { a.getJSONObject(it) } } }.getOrDefault(emptyList())

    fun started() = runCatching { host.startListening() }

    fun stopped() = runCatching { host.stopListening() }

    private fun cellsFor(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val cols = layout.columnsOf(Screen.MAIN)
        if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
            return info.targetCellWidth.coerceIn(1, cols) to info.targetCellHeight.coerceIn(1, 8)
        }
        val density = context.resources.displayMetrics.density
        val w = ceil((info.minWidth / density + 16f) / 96f).toInt().coerceIn(1, cols)
        val h = ceil((info.minHeight / density + 16f) / 84f).toInt().coerceIn(1, 8)
        return w to h
    }

    private fun save() {
        val array = JSONArray()
        for (w in items) array.put(JSONObject().put("id", w.id).put("page", w.page).put("w", w.cells.first).put("h", w.cells.second))
        prefs.edit().putString(ITEMS, array.toString()).apply()
    }

    companion object {
        /** Apps that have home screen widgets, as last read; the drawer's app menu offers "widgets" for them. */
        @Volatile
        private var withWidgets: Set<String> = emptySet()

        fun offers(pkg: String) = pkg in withWidgets

        const val PREFIX = "appwidget:"
        private const val RECONFIGURE = 0x6f6d
        private const val HOST_ID = 0x6f6d61
        private const val ITEMS = "items"
        private const val ASIDE = "aside"
        private const val NONE = -1
    }
}
