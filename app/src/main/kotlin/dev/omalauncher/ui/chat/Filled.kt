package dev.omalauncher.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatFill
import dev.omalauncher.chat.ChatFill.What
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.theme.Palette
import java.text.NumberFormat

/** "17%, 68k of 400k tokens" */
@Composable
internal fun contextValue(session: ChatSession) = stringResource(R.string.chat_context_value, tokens(session.contextTokens), session.context100, tokens(session.contextRoom))

@Composable
internal fun tokens(count: Int) =
    when {
        count < 1_000 -> "$count"
        count < 999_500 -> stringResource(R.string.chat_tokens_thousands, (count + 500) / 1000)
        else -> stringResource(R.string.chat_tokens_millions, NumberFormat.getInstance().apply { maximumFractionDigits = 1 }.format(count / 1_000_000.0))
    }

/** Fork: what takes room in the context, the most first, each with what it's made of. */
@Composable
internal fun Filled(
    fill: List<ChatFill>,
    onAway: () -> Unit,
) {
    if (fill.isEmpty()) return
    SheetHeading(stringResource(R.string.chat_fill))
    val all = fill.sumOf { it.tokens }
    for (one in fill) Taken(one, all, onAway)
}

@Composable
private fun Taken(
    one: ChatFill,
    all: Int,
    onAway: () -> Unit,
) {
    val (name, about) =
        when (one.what) {
            What.Talk -> R.string.chat_fill_talk to R.string.chat_fill_talk_about
            What.Skills -> R.string.chat_fill_skills to R.string.chat_fill_skills_about
            What.Rules -> R.string.chat_fill_rules to R.string.chat_fill_rules_about
            What.Connectors -> R.string.chat_fill_connectors to R.string.chat_fill_connectors_about
            What.Itself -> R.string.chat_fill_itself to R.string.chat_fill_itself_about
            What.Rest -> R.string.chat_fill_rest to R.string.chat_fill_rest_about
        }
    var open by remember { mutableStateOf(false) }
    val turn = { open = !open }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = turn)
            .semantics { if (open) collapse { turn(); true } else expand { turn(); true } }
            .heightIn(min = 52.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stringResource(name), Modifier.weight(1f), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp))
            BasicText(tokens(one.tokens), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold))
            Glyph(if (open) Mark.Up else Mark.Down, Faint, 14)
        }
        // Its share of what's filled, not how near the end it is: no warning in its colour.
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.foreground.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth((one.tokens.toFloat() / all).coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(Palette.accent))
        }
    }
    AnimatedVisibility(open) {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Meaning(stringResource(about))
            val openFile = LocalOpenFile.current
            for (part in one.parts) {
                val path = part.path
                val press =
                    if (path == null) {
                        Modifier.semantics(mergeDescendants = true) {}
                    } else {
                        Modifier.clickable(role = Role.Button) {
                            onAway()
                            openFile(path)
                        }
                    }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(press).heightIn(min = if (path == null) 32.dp else 48.dp).padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(part.name, Modifier.weight(1f), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (path == null) Palette.foreground else Palette.accent), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    BasicText(tokens(part.tokens), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
                }
            }
        }
    }
}
