package dev.omalauncher.ui.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.omalauncher.BuildConfig
import dev.omalauncher.R
import dev.omalauncher.system.ForkNews
import dev.omalauncher.system.NewsItem
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.LocalPanelScrollEnd
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import java.time.ZoneId

/** Fork: what came with the last update, then what came before it by day. */
@Composable
internal fun NewsScreen(
    news: ForkNews,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(news) { news.seen() }
    val context = LocalContext.current
    OverlayPanel(stringResource(R.string.fork_news), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        LazyColumn(contentPadding = LocalPanelScrollEnd.current, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (news.fresh.isNotEmpty()) {
                item(key = "fresh") { Changes(stringResource(R.string.fork_news_fresh, BuildConfig.VERSION_NAME), news.fresh, fresh = true) }
            }
            items(news.earlier, key = { it.date.toString() }) { day ->
                val at = day.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                Changes(DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE), day.items)
            }
        }
    }
}

@Composable
private fun Changes(
    title: String,
    items: List<NewsItem>,
    fresh: Boolean = false,
) {
    val (author, ours) = items.partition { it.author }
    Column(Modifier.card(padding = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BasicText(title, Modifier.semantics { heading() }, style = Mono.copy(color = if (fresh) Palette.accent else Palette.muted, fontSize = TextSize.Body))
        ours.forEach { Change(it) }
        if (author.isNotEmpty()) {
            BasicText(stringResource(R.string.fork_news_author), Modifier.padding(top = if (ours.isEmpty()) 0.dp else 4.dp).semantics { heading() }, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            author.forEach { Change(it) }
        }
    }
}

@Composable
private fun Change(item: NewsItem) {
    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(item.title, style = Mono.copy(fontSize = TextSize.Item, fontWeight = FontWeight.Medium))
        if (item.about.isNotEmpty()) BasicText(item.about, style = Mono.copy(color = Palette.foreground.copy(alpha = 0.75f), fontSize = TextSize.Body))
    }
}
