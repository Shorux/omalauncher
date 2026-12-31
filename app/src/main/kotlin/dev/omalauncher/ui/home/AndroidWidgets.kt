package dev.omalauncher.ui.home

import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.laysOutTextBeforeKeys
import dev.omalauncher.widgets.AndroidWidget
import dev.omalauncher.widgets.AppWidgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fork: another app's widget on a home tile. */
@Composable
internal fun AndroidWidgetTile(
    item: AndroidWidget,
    widgets: AppWidgets,
    focused: Boolean,
    modifier: Modifier,
) {
    val info = remember(item.id) { runCatching { widgets.manager.getAppWidgetInfo(item.id) }.getOrNull() }
    BoxWithConstraints(modifier) {
        if (info == null) {
            Box(
                Modifier.fillMaxSize().clip(LauncherStyle.shape(20.dp)).background(Palette.surface.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(stringResource(R.string.fork_widget_unavailable), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            }
            return@BoxWithConstraints
        }
        val w = maxWidth.value
        val h = maxHeight.value
        val night = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK
        key(night) {
            AndroidView(
                factory = { ctx -> widgets.host.createView(ctx, item.id, info).apply { setPadding(0, 0, 0, 0) } },
                // Rounded like home's other tiles, as Android 12+ launchers clip widgets to their own corners.
                modifier = Modifier.fillMaxSize().clip(LauncherStyle.shape(16.dp)),
                update = { view -> resize(view, w, h) },
            )
        }
    }
}

private fun resize(
    view: AppWidgetHostView,
    w: Float,
    h: Float,
) {
    val size = "${w.toInt()}x${h.toInt()}"
    if (view.tag == size) return
    view.tag = size
    runCatching {
        if (Build.VERSION.SDK_INT >= 31) {
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h)))
        } else {
            @Suppress("DEPRECATION")
            view.updateAppWidgetSize(null, w.toInt(), h.toInt(), w.toInt(), h.toInt())
        }
    }
}

private class Offer(
    val info: AppWidgetProviderInfo,
    val label: String,
    val app: String,
)

/** Fork: the list of other apps' widgets, from home's long-press menu; adds the one tapped to the page it came from. */
@Composable
internal fun AndroidWidgetPicker(runtime: Runtime) {
    val widgets = runtime.widgets.appWidgets
    val page = widgets.picking ?: return
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Pair<Int, AppWidgetProviderInfo>?>(null) }

    fun close() {
        widgets.picking = null
        widgets.only = null
    }

    fun finish(id: Int) {
        pending = null
        widgets.add(id, page)
        close()
    }

    val configure =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val (id, _) = pending ?: return@rememberLauncherForActivityResult
            if (result.resultCode == Activity.RESULT_OK) {
                finish(id)
            } else {
                pending = null
                widgets.discard(id)
            }
        }

    fun configured(
        id: Int,
        info: AppWidgetProviderInfo,
    ) {
        val intent = widgets.configureIntent(id, info)
        if (intent == null) {
            finish(id)
            return
        }
        pending = id to info
        // A setup screen that isn't exported can't be started from here; the widget then goes on as it is.
        if (runCatching { configure.launch(intent) }.isFailure) finish(id)
    }

    val bind =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val (id, info) = pending ?: return@rememberLauncherForActivityResult
            if (result.resultCode == Activity.RESULT_OK) {
                configured(id, info)
            } else {
                pending = null
                widgets.discard(id)
            }
        }

    fun pick(info: AppWidgetProviderInfo) {
        val id = widgets.allocate()
        if (widgets.bind(id, info)) {
            configured(id, info)
        } else {
            pending = id to info
            if (runCatching { bind.launch(widgets.bindIntent(id, info)) }.isFailure) {
                pending = null
                widgets.discard(id)
            }
        }
    }

    BackHandler { close() }
    var query by remember { mutableStateOf("") }
    val only = widgets.only
    val offers by produceState<List<Offer>?>(null) {
        value =
            withContext(Dispatchers.IO) {
                val pm = context.packageManager
                widgets.providers().map { info ->
                    val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString() }.getOrDefault(info.provider.packageName)
                    Offer(info, runCatching { info.loadLabel(pm) }.getOrNull() ?: app, app)
                }.sortedWith(compareBy({ it.app.lowercase() }, { it.label.lowercase() }))
            }
    }
    val title = Mono.copy(fontFamily = LauncherStyle.font, color = Palette.foreground)
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(10f)
            .background(Palette.background)
            .clickable(enabled = false) {},
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val heading = only?.let { pkg -> offers?.firstOrNull { it.info.provider.packageName == pkg }?.app } ?: stringResource(R.string.fork_widgets_title)
                BasicText(heading, Modifier.weight(1f), style = title.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Palette.surface).clickable { close() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("✕", style = title.copy(fontSize = 18.sp))
                }
            }
            if (only == null) {
                // Search by the widget's name or its app's, as the drawer's search does.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(LauncherStyle.shape(28.dp))
                        .background(Palette.surface)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    if (query.isEmpty()) BasicText(stringResource(R.string.fork_widgets_search), style = title.copy(color = Palette.muted, fontSize = 16.sp))
                    androidx.compose.foundation.text.BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = title.copy(fontSize = 16.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.accent),
                        modifier = Modifier.laysOutTextBeforeKeys().fillMaxWidth(),
                    )
                }
            }
            val words = query.trim().lowercase()
            val list =
                offers?.filter { o ->
                    (only == null || o.info.provider.packageName == only) &&
                        (words.isEmpty() || o.label.lowercase().contains(words) || o.app.lowercase().contains(words))
                }
            if (list == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    BasicText("…", style = title.copy(color = Palette.muted, fontSize = 24.sp))
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    var last: String? = null
                    for (offer in list) {
                        val group = offer.info.provider.packageName + "@" + offer.info.profile.hashCode()
                        if (group != last && only == null) {
                            last = group
                            item(key = "app:" + group) {
                                BasicText(
                                    offer.app,
                                    Modifier.padding(start = 8.dp, top = 14.dp, bottom = 2.dp),
                                    style = title.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent),
                                )
                            }
                        }
                        item(key = offer.info.provider.flattenToString() + "@" + offer.info.profile.hashCode()) {
                            OfferCard(offer) { if (pending == null) pick(offer.info) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfferCard(
    offer: Offer,
    onPick: () -> Unit,
) {
    val context = LocalContext.current
    val density = context.resources.displayMetrics.densityDpi
    val preview by produceState<ImageBitmap?>(null, offer.info) {
        value =
            withContext(Dispatchers.IO) {
                runCatching {
                    (offer.info.loadPreviewImage(context, density) ?: offer.info.loadIcon(context, density))
                        ?.let { d -> bitmapOf(d).asImageBitmap() }
                }.getOrNull()
            }
    }
    val text = Mono.copy(fontFamily = LauncherStyle.font, color = Palette.foreground)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(LauncherStyle.shape(24.dp))
            .background(Palette.surface)
            .clickable(onClick = onPick)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 180.dp), contentAlignment = Alignment.Center) {
            preview?.let { Image(it, offer.label, Modifier.heightIn(max = 180.dp).clip(LauncherStyle.shape(16.dp)), contentScale = ContentScale.Fit) }
        }
        Spacer(Modifier.size(10.dp))
        BasicText(offer.label, style = text.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 2)
    }
}

private fun bitmapOf(d: android.graphics.drawable.Drawable): android.graphics.Bitmap {
    val w = d.intrinsicWidth.coerceIn(1, 900)
    val h = d.intrinsicHeight.coerceIn(1, 900)
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    d.setBounds(0, 0, w, h)
    d.draw(canvas)
    return bmp
}
