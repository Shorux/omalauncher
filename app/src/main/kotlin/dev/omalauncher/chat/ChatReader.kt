package dev.omalauncher.chat

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.R
import dev.omalauncher.voice.Speaker

/** Fork: reads an answer aloud, with the voice the phone has. */
@MainThread
class ChatReader(
    private val context: Context,
) {
    private val speaker by lazy { Speaker(context) }
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus =
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            // A call, or something else that talks.
            .setOnAudioFocusChangeListener({ if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }, main)
            .build()

    /** The answer being read. */
    var reading by mutableStateOf<String?>(null)
        private set

    fun read(text: String) {
        stop()
        val parts = aloud(text)
        if (parts.isEmpty()) return
        reading = text
        audio.requestAudioFocus(focus)
        parts.forEach(speaker::speak)
        main.postDelayed(watch, WATCH_MS)
    }

    fun stop() {
        if (reading == null) return
        reading = null
        main.removeCallbacks(watch)
        speaker.stop()
        audio.abandonAudioFocusRequest(focus)
    }

    private val watch =
        object : Runnable {
            override fun run() {
                if (reading == null) return
                if (speaker.speaking) {
                    main.postDelayed(this, WATCH_MS)
                    return
                }
                val failed = speaker.problem != null
                stop()
                if (failed) Toast.makeText(context, R.string.chat_aloud_failed, Toast.LENGTH_LONG).show()
            }
        }

    internal companion object {
        private const val WATCH_MS = 300L

        /** An engine takes some 4000 letters at once. */
        private const val PART = 1500

        /** What there is to hear: no code, no addresses, a table as its cells. */
        fun aloud(text: String): List<String> =
            text
                .replace(Regex("(?s)```.*?(```|$)"), "\n")
                .lines()
                .map { it.trim() }
                .filterNot { Regex("[|:\\-\\s]+").matches(it) || Regex("([*_]\\s*){3,}").matches(it) }
                .map { line -> if (line.startsWith("|")) line.trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") else line }
                .map {
                    it
                        .replace(Regex("^(#{1,6}|>|[-*+])\\s+(\\[[ xX]]\\s+)?"), "")
                        .replace(Regex("!?\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
                        .replace(Regex("https?://\\S+"), "")
                        .replace(Regex("\\*\\*|__|~~|`|\\*"), "")
                        .trim()
                }.filter { line -> line.any { it.isLetterOrDigit() } }
                .flatMap(::parts)

        private fun parts(line: String): List<String> {
            val out = ArrayList<String>()
            var rest = line
            while (rest.length > PART) {
                val end = rest.lastIndexOf(". ", PART).takeIf { it > 0 } ?: rest.lastIndexOf(' ', PART).takeIf { it > 0 } ?: PART
                out += rest.take(end + 1).trim()
                rest = rest.drop(end + 1)
            }
            return out + rest.trim()
        }
    }
}
