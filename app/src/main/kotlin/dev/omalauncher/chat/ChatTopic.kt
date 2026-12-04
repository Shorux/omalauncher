package dev.omalauncher.chat

import androidx.compose.runtime.Immutable

/**
 * Fork: what a chat is begun for elsewhere in the launcher: a widget to change, files to ask about. What Claude has to
 * know for it is in [about], which it's told besides the user's words: the chat itself has only those.
 */
@Immutable
class ChatTopic(
    /** Over an empty chat, with [name] in it. */
    val title: Int? = null,
    val name: String = "",
    /** What the user is to write. */
    val note: Int? = null,
    /** In the empty field. */
    val hint: Int? = null,
    /** Said at once, with [name] in them, when there's nothing to add to it. */
    val words: Int? = null,
    val about: String? = null,
    val files: List<String> = emptyList(),
    val folder: String? = null,
    /** For something untrusted: Claude looks, and changes and runs nothing. */
    val readOnly: Boolean = false,
)
