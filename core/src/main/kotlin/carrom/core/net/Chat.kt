package carrom.core.net

/** The faces a player can pull. They travel by position, so add new ones at the end. */
enum class Face(val emoji: String, val says: String) {
    THUMB("\uD83D\uDC4D", "Thumbs up"),
    PLEASE("\uD83D\uDE4F", "Please"),
    LAUGH("\uD83D\uDE02", "Laughing"),
    WOW("\uD83D\uDE2E", "Surprised"),
    CRY("\uD83D\uDE2D", "Crying"),
    ANGRY("\uD83D\uDE21", "Angry"),
}

object Chat {
    const val MAX = 140

    /** How many lines each phone remembers. */
    const val KEEP = 40

    /** Most things one player can say or pull in [WINDOW_NANOS]. */
    const val MOST = 6
    const val WINDOW_NANOS = 5_000_000_000L

    /** What a player typed, fit to send and to show, or null if nothing is left of it. */
    fun clean(text: String): String? {
        val plain = buildString {
            for (c in text) when {
                c.isWhitespace() || c.isISOControl() -> append(' ')
                c in TRICKS -> {}
                else -> append(c)
            }
        }
        var cut = plain.replace(SPACES, " ").trim().take(MAX)
        // Do not cut an emoji in half.
        if (cut.isNotEmpty() && cut.last().isHighSurrogate()) cut = cut.dropLast(1)
        return cut.trim().takeIf { line -> line.any { it != ' ' && it !in JOINERS } }
    }

    private val SPACES = Regex(" +")

    // Marks that turn the text round or hide in it. The two joiners are left
    // alone: Hindi and many emoji are spelled with them.
    private val TRICKS = ('\u202A'..'\u202E') + ('\u2066'..'\u2069') + listOf('\u200B', '\u200E', '\u200F', '\u2060', '\uFEFF')
    private val JOINERS = listOf('\u200C', '\u200D', '\uFE0F')
}

/** Lets through [most] things in any stretch of [nanos]. */
class Pace(private val most: Int, private val nanos: Long, private val clock: () -> Long) {
    private val times = ArrayDeque<Long>()

    fun take(): Boolean {
        val now = clock()
        while (times.isNotEmpty() && now - times.first() >= nanos) times.removeFirst()
        if (times.size >= most) return false
        times.addLast(now)
        return true
    }
}
