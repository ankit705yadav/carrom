package app.carrom.p2p.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import carrom.core.net.Chat
import carrom.core.net.Emoji
import carrom.core.net.Protocol
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** The reactions and the lines this player keeps ready. The friend cannot tell which they are. */
class Sayings(context: Context, file: String = "sayings") {
    private val prefs = context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    /** What opens when the reactions are held or tapped, from left to right. */
    var reactions by mutableStateOf(prefs.getString(REACTIONS, null)?.let(Reactions::read) ?: Reactions.FIRST)
        private set

    /** The lines that open when the chat is held, the one nearest the thumb first. */
    var lines by mutableStateOf(prefs.getString(LINES, null)?.let(Lines::read) ?: Lines.FIRST)
        private set

    /** How much has been shown of holding and sliding: 0 nothing, 1 the reactions, 2 the lines as well. */
    var taught by mutableIntStateOf(prefs.getInt(TAUGHT, 0))
        private set

    /** Step [step] was seen or done, and is not shown again. */
    fun learned(step: Int) {
        if (taught == step) teachFrom(step + 1)
    }

    fun teachFrom(step: Int) {
        taught = step
        prefs.edit { putInt(TAUGHT, step) }
    }

    /** Reaction [n] is [emoji] from now on. */
    fun changeReaction(n: Int, emoji: String) {
        reactions = Reactions.changed(reactions, n, emoji)
        prefs.edit { putString(REACTIONS, Reactions.write(reactions)) }
    }

    fun firstReactions() {
        reactions = Reactions.FIRST
        prefs.edit { remove(REACTIONS) }
    }

    /** Line [n] says [text] from now on, or is gone if that is nothing. One past the last adds a line. */
    fun changeLine(n: Int, text: String) {
        lines = Lines.changed(lines, n, text)
        prefs.edit { putString(LINES, Lines.write(lines)) }
    }

    fun firstLines() {
        lines = Lines.FIRST
        prefs.edit { remove(LINES) }
    }

    private companion object {
        const val REACTIONS = "reactions"
        const val LINES = "lines"
        const val TAUGHT = "taught"
    }
}

private val texts = ListSerializer(String.serializer())

/** Null if it is not a list as [Lines.write] and [Reactions.write] leave it. */
private fun listed(text: String): List<String>? = try {
    Protocol.json.decodeFromString(texts, text)
} catch (_: IllegalArgumentException) {
    null
}

/** The emoji a player can react with. There are always as many, so that each keeps its place under the thumb. */
object Reactions {
    val FIRST = Emoji.OLD

    /** One that has a place already changes places, so that none is there twice. */
    fun changed(all: List<String>, n: Int, emoji: String): List<String> {
        if (n !in all.indices || !Emoji.isOne(emoji)) return all
        return all.mapIndexed { i, old -> if (i == n) emoji else if (old == emoji) all[n] else old }
    }

    fun write(all: List<String>): String = Protocol.json.encodeToString(texts, all)

    fun read(text: String): List<String>? = listed(text)?.takeIf { it.size == FIRST.size && it.all(Emoji::isOne) }

    /** To choose from without looking for them in the keyboard. */
    val MANY = (
        "\uD83E\uDD23 \uD83D\uDE02 \uD83D\uDE01 \uD83D\uDE0A \uD83D\uDE0D \uD83D\uDE18 " + // laughing, happy, in love
            "\uD83D\uDE0E \uD83D\uDE0F \uD83D\uDE09 \uD83D\uDE1C \uD83E\uDD2A \uD83E\uDD29 " + // cool, cheeky, dazzled
            "\uD83D\uDE2D \uD83D\uDE22 \uD83E\uDD7A \uD83D\uDE31 \uD83D\uDE2E \uD83D\uDE33 " + // sad, frightened, surprised
            "\uD83E\uDD2C \uD83D\uDE21 \uD83D\uDE44 \uD83E\uDD26 \uD83E\uDD37 \uD83E\uDD14 " + // cross, fed up, thinking
            "\uD83D\uDE34 \uD83E\uDD75 \uD83E\uDD2E \uD83D\uDC80 \uD83E\uDD21 \uD83D\uDE08 " + // sleepy, unwell, wicked
            "\uD83D\uDE4F \uD83D\uDC4D \uD83D\uDC4E \uD83D\uDC4F \uD83D\uDCAA \uD83E\uDD1D " + // hands
            "\u2764\uFE0F \uD83D\uDC94 \uD83D\uDD25 \uD83C\uDF89 \uD83C\uDFC6 \uD83C\uDFB2" // hearts, fire, a party, a cup, a die
        ).split(" ")
}

/**
 * The ready-made lines of the chat, the one nearest the thumb first. They go out as ordinary words, so any
 * version of the app shows them and they can change freely.
 */
object Lines {
    /** As many as there is room for over the thumb. */
    const val MOST = 10

    /** Longer ones would not fit across the screen. */
    const val LONGEST = 40

    val FIRST = listOf(
        "Kya shot tha!", "Ek aur board?", "Queen meri hai", "Bach gaye!", "Arre yaar!", "Shabash!", "Jaldi karo yaar!", "Foul ho gaya",
    )

    /** Fit to be sent as it stands, or null if nothing is left. */
    fun clean(text: String): String? = Chat.clean(text.take(LONGEST))

    fun changed(lines: List<String>, n: Int, text: String): List<String> {
        val line = clean(text)
        return when {
            n in lines.indices -> if (line == null) lines.filterIndexed { i, _ -> i != n } else lines.mapIndexed { i, old -> if (i == n) line else old }
            line != null && lines.size < MOST -> lines + line
            else -> lines
        }
    }

    fun write(lines: List<String>): String = Protocol.json.encodeToString(texts, lines)

    /** Null if it cannot be read. An empty list is a choice like any other. */
    fun read(text: String): List<String>? = listed(text)?.mapNotNull(::clean)?.take(MOST)
}
