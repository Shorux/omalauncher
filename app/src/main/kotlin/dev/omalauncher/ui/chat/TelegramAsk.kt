package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatAsk
import dev.omalauncher.chat.telegramAct
import dev.omalauncher.chat.telegramFields
import dev.omalauncher.ui.Palette

@Composable
internal fun telegramTitle(ask: ChatAsk): String? =
    when (telegramAct(ask.tool)) {
        "send_confirm" -> stringResource(R.string.chat_tg_send)
        "press_confirm" -> stringResource(R.string.chat_tg_press)
        "save_to_saved" -> stringResource(R.string.chat_tg_saved)
        "save_draft" -> stringResource(R.string.chat_tg_draft)
        "mark_read" -> stringResource(R.string.chat_tg_read)
        else -> null
    }

/** Fork: who gets what, each line wrapped, so that nothing is agreed to unseen. */
@Composable
internal fun TelegramFields(ask: ChatAsk) =
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.07f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for ((key, text) in telegramFields(ask.input)) {
            val label =
                when (key) {
                    "to" -> stringResource(if (telegramAct(ask.tool) == "press_confirm") R.string.chat_tg_chat else R.string.chat_tg_to)
                    "chat" -> stringResource(R.string.chat_tg_chat)
                    "from_chat" -> stringResource(R.string.chat_tg_from)
                    "button" -> stringResource(R.string.chat_tg_button)
                    "text" -> stringResource(R.string.chat_tg_text)
                    "files" -> stringResource(R.string.chat_tg_files)
                    else -> key
                }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(label, style = Sans.copy(fontSize = 13.sp, color = Faint))
                SelectionContainer { BasicText(text, style = Sans.copy(fontSize = 16.sp, lineHeight = 22.sp)) }
            }
        }
    }
